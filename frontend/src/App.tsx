import React, { useState, useMemo, useEffect } from 'react';
import { Sidebar, NavTab } from './components/layout/Sidebar';
import { Header } from './components/layout/Header';
import { WorkflowList } from './components/workflows/WorkflowList';
import { CreateWorkflowModal } from './components/workflows/CreateWorkflowModal';
import { WorkflowEditor } from './components/editor/WorkflowEditor';
import { RunsList } from './components/runs/RunsList';
import { RunDetailModal } from './components/runs/RunDetailModal';
import { TaskCatalogView } from './components/catalog/TaskCatalogView';
import { SettingsView } from './components/settings/SettingsView';
import { CommandPalette } from './components/common/CommandPalette';
import { DashboardView } from './components/dashboard/DashboardView';

import { Workflow, TaskDefinition } from './types/workflow';
import { WorkflowRun } from './types/run';
import { TaskTypeDefinition } from './types/catalog';
import { validateDag } from './utils/dag';
import { api } from './api';

export const App: React.FC = () => {
  const [currentTab, setCurrentTab] = useState<NavTab>('dashboard');
  const [selectedWorkspace, setSelectedWorkspace] = useState(
    () => localStorage.getItem('flowforge.workspaceLabel') || 'Local workspace'
  );

  const [workflows, setWorkflows] = useState<Workflow[]>([]);
  const [activeWorkflowId, setActiveWorkflowId] = useState<string | null>(null);
  const [runs, setRuns] = useState<WorkflowRun[]>([]);
  const [apiError, setApiError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [backendConnected, setBackendConnected] = useState<boolean | null>(null);
  const [editorDirty, setEditorDirty] = useState(false);

  useEffect(() => {
    Promise.all([api.workflows(), api.runs()])
      .then(([wf, run]) => {
        setWorkflows(wf);
        setRuns(run);
        setBackendConnected(true);
      })
      .catch((error: Error) => {
        setApiError(error.message);
        setBackendConnected(false);
      })
      .finally(() => setLoading(false));
  }, []);

  const [isCreateModalOpen, setIsCreateModalOpen] = useState(false);
  const [isCommandPaletteOpen, setIsCommandPaletteOpen] = useState(false);
  const [selectedRunDetail, setSelectedRunDetail] = useState<WorkflowRun | null>(null);
  const [focusedTaskId, setFocusedTaskId] = useState<string | null>(null);

  useEffect(() => {
    const openQuickSearch = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault();
        setIsCommandPaletteOpen((open) => !open);
      }
    };
    window.addEventListener('keydown', openQuickSearch);
    return () => window.removeEventListener('keydown', openQuickSearch);
  }, []);

  const activeWorkflow = useMemo(() => {
    return workflows.find((w) => w.id === activeWorkflowId) || null;
  }, [workflows, activeWorkflowId]);

  const activeDagValidation = useMemo(() => {
    if (!activeWorkflow) return undefined;
    return validateDag(
      activeWorkflow.tasks.map((t) => t.id),
      activeWorkflow.dependencies
    );
  }, [activeWorkflow]);

  const confirmNavigationIfDirty = (): boolean => {
    if (!editorDirty) return true;
    const discard = window.confirm(
      'You have unsaved graph or task edits in the editor. Discard unsaved changes and continue?'
    );
    if (discard) setEditorDirty(false);
    return discard;
  };

  const handleSelectWorkflow = (wfId: string) => {
    if (wfId !== activeWorkflowId && !confirmNavigationIfDirty()) return;
    setActiveWorkflowId(wfId);
    setCurrentTab('workflows');
  };

  const handleSaveWorkflow = async (updated: Workflow): Promise<Workflow> => {
    const graph = validateDag(
      updated.tasks.map((task) => task.id),
      updated.dependencies
    );
    if (!graph.isValid) {
      throw new Error(graph.error || 'Workflow dependencies are invalid.');
    }
    const saved = await api.updateWorkflow(updated);
    setWorkflows((prev) => prev.map((w) => (w.id === saved.id ? saved : w)));
    setApiError(null);
    return saved;
  };

  const handleCreateWorkflow = async (newWf: Workflow) => {
    try {
      const saved = await api.createWorkflow(newWf);
      setWorkflows((prev) => [saved, ...prev]);
      setActiveWorkflowId(saved.id);
      setCurrentTab('workflows');
      setEditorDirty(false);
      setApiError(null);
    } catch (error) {
      setApiError((error as Error).message);
    }
  };

  const handleDeleteWorkflow = async (id: string) => {
    try {
      await api.deleteWorkflow(id);
      setWorkflows((previous) => previous.filter((workflow) => workflow.id !== id));
      if (activeWorkflowId === id) {
        setActiveWorkflowId(null);
        setEditorDirty(false);
      }
      setApiError(null);
    } catch (error) {
      setApiError(`Could not delete workflow: ${(error as Error).message}`);
    }
  };

  const handleNewRunCreated = (newRun: WorkflowRun) => {
    setRuns((prev) => [newRun, ...prev]);
    api
      .workflows()
      .then((fresh) => {
        setWorkflows(fresh);
        setBackendConnected(true);
      })
      .catch((error: Error) => setApiError(error.message));
  };

  const handleDeleteRun = async (runId: string) => {
    try {
      await api.deleteRun(runId);
      setRuns((previous) => previous.filter((run) => run.id !== runId));
      setSelectedRunDetail((selected) => selected?.id === runId ? null : selected);
      setApiError(null);
    } catch (error) {
      setApiError(`Could not delete run history: ${(error as Error).message}`);
    }
  };

  const handleClearRunHistory = async () => {
    try {
      await api.clearRunHistory();
      setRuns([]);
      setSelectedRunDetail(null);
      setApiError(null);
    } catch (error) {
      setApiError(`Could not clear run history: ${(error as Error).message}`);
    }
  };

  const handleNavigateToTaskInGraph = (workflowId: string, taskId: string) => {
    if (!workflows.some((w) => w.id === workflowId)) {
      setApiError('That workflow definition was deleted; its run history remains available.');
      return;
    }
    if (workflowId !== activeWorkflowId && !confirmNavigationIfDirty()) return;
    setActiveWorkflowId(workflowId);
    setFocusedTaskId(taskId);
    setSelectedRunDetail(null);
    setCurrentTab('workflows');
  };

  const handleUseTemplateInWorkflow = async (tpl: TaskTypeDefinition) => {
    if (!activeWorkflow && workflows.length === 0) {
      setApiError('Create a workflow before adding catalog tasks.');
      setCurrentTab('workflows');
      setIsCreateModalOpen(true);
      return;
    }
    const targetWf = activeWorkflow || workflows[0];
    if (!targetWf) return;
    const newId = `${tpl.type}-${crypto.randomUUID().slice(0, 6)}`;
    const newTask: TaskDefinition = {
      id: newId,
      name: tpl.name,
      type: tpl.type,
      description: tpl.description,
      status: 'PENDING',
      config: { ...tpl.defaultConfig },
      position: { x: 160 + targetWf.tasks.length * 140, y: 180 },
    };
    try {
      const saved = await handleSaveWorkflow({
        ...targetWf,
        tasks: [...targetWf.tasks, newTask],
      });
      setActiveWorkflowId(saved.id);
      setFocusedTaskId(newId);
      setCurrentTab('workflows');
    } catch (error) {
      setApiError((error as Error).message);
    }
  };

  const handleResetFactoryData = () => {
    api
      .workflows()
      .then((wf) => {
        setWorkflows(wf);
        setBackendConnected(true);
        setApiError(null);
      })
      .catch((error: Error) => {
        setApiError(error.message);
        setBackendConnected(false);
      });
    api
      .runs()
      .then(setRuns)
      .catch((error: Error) => setApiError(error.message));
    setActiveWorkflowId(null);
    setEditorDirty(false);
  };

  return (
    <div className="flex h-screen w-screen min-w-0 overflow-hidden bg-forge-bg font-sans text-forge-text">
      <Sidebar
        currentTab={currentTab}
        onTabChange={(tab) => {
          if (tab !== currentTab && !confirmNavigationIfDirty()) return;
          setCurrentTab(tab);
          if (tab !== 'workflows') {
            setActiveWorkflowId(null);
          }
        }}
        selectedWorkspace={selectedWorkspace}
        workflowCount={workflows.length}
        runCount={runs.length}
        backendConnected={backendConnected}
      />

      <div className="flex-1 flex flex-col h-screen overflow-hidden min-w-0">
        <Header
          currentTab={currentTab}
          activeWorkflow={activeWorkflow}
          onNavigateToWorkflows={() => {
            if (!confirmNavigationIfDirty()) return;
            setActiveWorkflowId(null);
          }}
          onOpenCommandPalette={() => setIsCommandPaletteOpen(true)}
          dagValidation={activeDagValidation}
          onDeleteWorkflow={handleDeleteWorkflow}
        />

        <main className="flex-1 overflow-hidden relative flex flex-col min-h-0">
          {(apiError || loading) && (
            <div
              role={apiError ? 'alert' : 'status'}
              aria-live="polite"
              className={`px-4 py-2 text-xs flex items-center justify-between ${
                apiError ? 'text-rose-400 bg-rose-500/10 border-b border-rose-500/30' : 'text-forge-textMuted'
              }`}
            >
              <span>{apiError ? `Backend: ${apiError}` : 'Loading FlowForge data…'}</span>
              {apiError && (
                <button
                  type="button"
                  onClick={() => setApiError(null)}
                  className="text-[11px] font-mono underline hover:text-rose-200"
                >
                  Dismiss
                </button>
              )}
            </div>
          )}

          {currentTab === 'dashboard' && (
            <DashboardView
              workflows={workflows}
              runs={runs}
              loading={loading}
              onCreateWorkflow={() => setIsCreateModalOpen(true)}
              onSelectWorkflow={handleSelectWorkflow}
              onSelectRun={setSelectedRunDetail}
              onOpenRuns={() => setCurrentTab('runs')}
            />
          )}

          {currentTab === 'workflows' &&
            (activeWorkflow ? (
              <WorkflowEditor
                workflow={activeWorkflow}
                onSaveWorkflow={handleSaveWorkflow}
                onNewRunCreated={handleNewRunCreated}
                onDirtyChange={setEditorDirty}
                focusedTaskId={focusedTaskId}
                onClearFocusedTask={() => setFocusedTaskId(null)}
              />
            ) : (
              <WorkflowList
                workflows={workflows}
                onSelectWorkflow={handleSelectWorkflow}
                onCreateWorkflow={() => setIsCreateModalOpen(true)}
                onDeleteWorkflow={handleDeleteWorkflow}
              />
            ))}

          {currentTab === 'runs' && (
            <RunsList
              runs={runs}
              onSelectRun={(run) => setSelectedRunDetail(run)}
              onDeleteRun={handleDeleteRun}
              onClearRunHistory={handleClearRunHistory}
            />
          )}

          {currentTab === 'catalog' && (
            <TaskCatalogView onUseTemplateInWorkflow={handleUseTemplateInWorkflow} />
          )}

          {currentTab === 'settings' && (
            <SettingsView
              onResetFactoryData={handleResetFactoryData}
              onWorkspaceNameSaved={setSelectedWorkspace}
            />
          )}
        </main>
      </div>

      <CreateWorkflowModal
        isOpen={isCreateModalOpen}
        onClose={() => setIsCreateModalOpen(false)}
        onCreateWorkflow={handleCreateWorkflow}
        existingIds={workflows.map((w) => w.id)}
      />

      <CommandPalette
        isOpen={isCommandPaletteOpen}
        onClose={() => setIsCommandPaletteOpen(false)}
        workflows={workflows}
        onSelectWorkflow={handleSelectWorkflow}
        onNavigate={(tab) => {
          if (tab !== currentTab && !confirmNavigationIfDirty()) return;
          setCurrentTab(tab);
          if (tab !== 'workflows') setActiveWorkflowId(null);
        }}
        onOpenCreateModal={() => setIsCreateModalOpen(true)}
      />

      {selectedRunDetail && (
        <RunDetailModal
          run={selectedRunDetail}
          isOpen={true}
          onClose={() => setSelectedRunDetail(null)}
          onNavigateToTaskInGraph={handleNavigateToTaskInGraph}
        />
      )}
    </div>
  );
};
