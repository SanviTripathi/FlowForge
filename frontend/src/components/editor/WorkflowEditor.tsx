import React, { useState, useEffect, useCallback, useMemo, useRef } from 'react';
import {
  ReactFlow,
  Background,
  MiniMap,
  Edge,
  Node,
  Connection,
  useNodesState,
  useEdgesState,
  MarkerType,
  BackgroundVariant,
  useReactFlow,
  ReactFlowProvider,
} from '@xyflow/react';
import {
  Save,
  Undo2,
  Play,
  RotateCcw,
  Upload,
  AlertCircle,
  CheckCircle2,
  GitCommitHorizontal,
  Trash2,
  Plus,
  X,
} from 'lucide-react';

import { Workflow, TaskDefinition, LayoutDirection } from '../../types/workflow';
import { LogEntry, WorkflowRun } from '../../types/run';
import { TaskNode } from './TaskNode';
import { DependencyEdge } from './DependencyEdge';
import { EditorToolbar } from './EditorToolbar';
import { TaskInspector } from './TaskInspector';
import { ExecutionLogDrawer } from './ExecutionLogDrawer';
import { AddTaskModal } from './AddTaskModal';
import { validateDag, getPrerequisites, getDependents, DagValidationResult } from '../../utils/dag';
import { computeDagLayout } from '../../utils/layout';
import {
  addTaskToWorkflow,
  connectTasks,
  disconnectEdge,
  insertTaskOnEdge,
  removeTaskFromWorkflow,
  updateTaskInWorkflow,
} from '../../utils/graphMutations';
import { api } from '../../api';

const nodeTypes = {
  taskNode: TaskNode,
};

const edgeTypes = {
  dependencyEdge: DependencyEdge,
};

interface WorkflowEditorInnerProps {
  workflow: Workflow;
  onSaveWorkflow: (updated: Workflow) => Promise<Workflow>;
  onNewRunCreated: (run: WorkflowRun) => void;
  onDirtyChange?: (dirty: boolean) => void;
  focusedTaskId?: string | null;
  onClearFocusedTask?: () => void;
}

function canonicalWorkflowSignature(wf: Workflow): string {
  return JSON.stringify({
    name: wf.name,
    description: wf.description,
    layoutDirection: wf.layoutDirection || 'LR',
    tasks: wf.tasks.map((t) => ({
      id: t.id,
      name: t.name,
      type: t.type,
      description: t.description,
      config: t.config,
      position: { x: Math.round(t.position.x), y: Math.round(t.position.y) },
    })),
    dependencies: wf.dependencies.map((d) => ({ source: d.source, target: d.target })),
  });
}

export const WorkflowEditorInner: React.FC<WorkflowEditorInnerProps> = ({
  workflow,
  onSaveWorkflow,
  onNewRunCreated,
  onDirtyChange,
  focusedTaskId,
  onClearFocusedTask,
}) => {
  const { fitView, zoomIn, zoomOut, setCenter } = useReactFlow();

  const [draft, setDraft] = useState<Workflow>(workflow);
  const [selectedTaskId, setSelectedTaskId] = useState<string | null>(null);
  const [selectedEdgeId, setSelectedEdgeId] = useState<string | null>(null);
  const [inspectorDirty, setInspectorDirty] = useState(false);

  const [showMinimap, setShowMinimap] = useState(false);
  const [showLogs, setShowLogs] = useState(false);
  const [modalState, setModalState] = useState<{
    open: boolean;
    mode: 'add' | 'insert';
    initialEdge: { source: string; target: string } | null;
  }>({ open: false, mode: 'add', initialEdge: null });

  const [pendingDeleteTaskId, setPendingDeleteTaskId] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);
  const [saveBanner, setSaveBanner] = useState<string | null>(null);
  const [editorError, setEditorError] = useState<string | null>(null);
  const [isExecuting, setIsExecuting] = useState(false);
  const [logs, setLogs] = useState<LogEntry[]>([]);

  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [inputName, setInputName] = useState<string>('');
  const [inputSizeLabel, setInputSizeLabel] = useState<string>('');
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const prevWorkflowIdRef = useRef<string>(workflow.id);

  // Sync persisted workflow prop into local draft when switching workflows or reloading clean copy
  useEffect(() => {
    const switchedWorkflow = prevWorkflowIdRef.current !== workflow.id;
    prevWorkflowIdRef.current = workflow.id;
    setDraft(workflow);
    if (switchedWorkflow) {
      setSelectedTaskId(null);
      setSelectedEdgeId(null);
      setInspectorDirty(false);
      setEditorError(null);
      setSaveBanner(null);
      setLogs([]);
      setTimeout(() => fitView({ padding: 0.25, duration: 250 }), 60);
    }
  }, [workflow, fitView]);

  const isDirty = useMemo(
    () => canonicalWorkflowSignature(draft) !== canonicalWorkflowSignature(workflow),
    [draft, workflow]
  );

  useEffect(() => {
    onDirtyChange?.(isDirty || inspectorDirty);
  }, [isDirty, inspectorDirty, onDirtyChange]);

  useEffect(() => {
    const handler = (event: BeforeUnloadEvent) => {
      if (isDirty || inspectorDirty) {
        event.preventDefault();
        event.returnValue = '';
      }
    };
    window.addEventListener('beforeunload', handler);
    return () => window.removeEventListener('beforeunload', handler);
  }, [isDirty, inspectorDirty]);

  const layoutDirection: LayoutDirection = draft.layoutDirection || 'LR';

  const validation: DagValidationResult = useMemo(() => {
    return validateDag(
      draft.tasks.map((t) => t.id),
      draft.dependencies
    );
  }, [draft.tasks, draft.dependencies]);

  const handleOpenInsertModalForEdge = useCallback((source: string, target: string) => {
    setModalState({ open: true, mode: 'insert', initialEdge: { source, target } });
  }, []);

  const handleRemoveDependency = useCallback((upstreamId: string, downstreamId: string) => {
    setDraft((curr) => {
      const res = disconnectEdge(curr, upstreamId, downstreamId);
      return res.workflow ?? curr;
    });
    setSelectedEdgeId(null);
    setEditorError(null);
  }, []);

  // Transform draft tasks -> React Flow nodes
  const initialNodes: Node[] = useMemo(() => {
    return draft.tasks.map((task) => ({
      id: task.id,
      type: 'taskNode',
      position: task.position,
      data: {
        ...task,
        isCyclic: validation.cyclicNodes.has(task.id),
        layoutDirection,
      } as unknown as Record<string, unknown>,
      selected: task.id === selectedTaskId,
    }));
  }, [draft.tasks, validation.cyclicNodes, selectedTaskId, layoutDirection]);

  // Transform draft dependencies -> React Flow edges
  const initialEdges: Edge[] = useMemo(() => {
    return draft.dependencies.map((dep) => {
      const isCyclicEdge = validation.cyclicEdges.has(`${dep.source}->${dep.target}`);
      const isSelected = dep.id === selectedEdgeId;
      const stroke = isCyclicEdge ? '#f59e0b' : isSelected ? '#3b82f6' : '#475569';
      return {
        id: dep.id,
        source: dep.source,
        target: dep.target,
        type: 'dependencyEdge',
        selected: isSelected,
        animated: isExecuting,
        data: {
          sourceId: dep.source,
          targetId: dep.target,
          isCyclic: isCyclicEdge,
          onInsertOnEdge: handleOpenInsertModalForEdge,
          onRemoveEdge: handleRemoveDependency,
        } as unknown as Record<string, unknown>,
        style: {
          stroke,
          strokeWidth: isCyclicEdge || isSelected ? 2.5 : 1.75,
        },
        markerEnd: {
          type: MarkerType.ArrowClosed,
          color: stroke,
          width: 18,
          height: 18,
        },
      };
    });
  }, [
    draft.dependencies,
    validation.cyclicEdges,
    selectedEdgeId,
    isExecuting,
    handleOpenInsertModalForEdge,
    handleRemoveDependency,
  ]);

  const [nodes, setNodes, onNodesChange] = useNodesState(initialNodes);
  const [edges, setEdges, onEdgesChange] = useEdgesState(initialEdges);

  useEffect(() => {
    setNodes(initialNodes);
  }, [initialNodes, setNodes]);

  useEffect(() => {
    setEdges(initialEdges);
  }, [initialEdges, setEdges]);

  // Focus task from RunDetailModal deep link
  useEffect(() => {
    if (focusedTaskId) {
      setSelectedTaskId(focusedTaskId);
      setSelectedEdgeId(null);
      const target = draft.tasks.find((t) => t.id === focusedTaskId);
      if (target) {
        setCenter(target.position.x + 130, target.position.y + 60, { zoom: 1.05, duration: 500 });
      }
      onClearFocusedTask?.();
    }
  }, [focusedTaskId, draft.tasks, setCenter, onClearFocusedTask]);

  const guardInspectorSwitch = useCallback((): boolean => {
    if (!inspectorDirty) return true;
    const discard = window.confirm(
      'You have unapplied edits in the Task Inspector. Discard them and switch selection?'
    );
    if (discard) setInspectorDirty(false);
    return discard;
  }, [inspectorDirty]);

  const handleNodeDragStop = useCallback((_: unknown, node: Node) => {
    setDraft((curr) => ({
      ...curr,
      tasks: curr.tasks.map((t) => (t.id === node.id ? { ...t, position: node.position } : t)),
    }));
  }, []);

  const onConnect = useCallback(
    (connection: Connection) => {
      if (!connection.source || !connection.target) return;
      const result = connectTasks(draft, connection.source, connection.target);
      if (result.error || !result.workflow) {
        setEditorError(result.error || 'Could not create connection.');
        return;
      }
      setDraft(result.workflow);
      setEditorError(null);
    },
    [draft]
  );

  const onNodeClick = useCallback(
    (_: React.MouseEvent, node: Node) => {
      if (node.id === selectedTaskId) return;
      if (!guardInspectorSwitch()) return;
      setSelectedTaskId(node.id);
      setSelectedEdgeId(null);
    },
    [selectedTaskId, guardInspectorSwitch]
  );

  const onEdgeClick = useCallback((_: React.MouseEvent, edge: Edge) => {
    setSelectedEdgeId(edge.id);
  }, []);

  const onPaneClick = useCallback(() => {
    if (selectedTaskId && !guardInspectorSwitch()) return;
    setSelectedTaskId(null);
    setSelectedEdgeId(null);
  }, [selectedTaskId, guardInspectorSwitch]);

  const handleUpdateTask = useCallback(
    (previousId: string, updatedTask: TaskDefinition): string | null => {
      const result = updateTaskInWorkflow(draft, previousId, updatedTask);
      if (result.error || !result.workflow) {
        return result.error || 'Failed to update task.';
      }
      setDraft(result.workflow);
      if (selectedTaskId === previousId && updatedTask.id !== previousId) {
        setSelectedTaskId(updatedTask.id);
      }
      setEditorError(null);
      return null;
    },
    [draft, selectedTaskId]
  );

  const handleRequestDeleteTask = useCallback(
    (taskId: string) => {
      const incoming = getPrerequisites(taskId, draft.dependencies);
      const outgoing = getDependents(taskId, draft.dependencies);
      if (incoming.length > 0 && outgoing.length > 0) {
        setPendingDeleteTaskId(taskId);
        return;
      }
      const res = removeTaskFromWorkflow(draft, taskId, 'disconnect');
      if (res.error || !res.workflow) {
        setEditorError(res.error || 'Failed to delete task.');
        return;
      }
      setDraft(res.workflow);
      if (selectedTaskId === taskId) {
        setSelectedTaskId(null);
        setInspectorDirty(false);
      }
      setEditorError(null);
    },
    [draft, selectedTaskId]
  );

  const handleConfirmDeleteTask = (policy: 'bridge' | 'disconnect') => {
    if (!pendingDeleteTaskId) return;
    const res = removeTaskFromWorkflow(draft, pendingDeleteTaskId, policy);
    if (res.error || !res.workflow) {
      setEditorError(res.error || 'Failed to delete task.');
      setPendingDeleteTaskId(null);
      return;
    }
    setDraft(res.workflow);
    if (selectedTaskId === pendingDeleteTaskId) {
      setSelectedTaskId(null);
      setInspectorDirty(false);
    }
    setPendingDeleteTaskId(null);
    setEditorError(null);
  };

  const handleAddDependency = useCallback(
    (upstreamId: string, downstreamId: string) => {
      const res = connectTasks(draft, upstreamId, downstreamId);
      if (res.error || !res.workflow) {
        setEditorError(res.error || 'Could not add dependency.');
        return;
      }
      setDraft(res.workflow);
      setEditorError(null);
    },
    [draft]
  );

  const handleAutoLayout = useCallback(
    (directionOverride?: LayoutDirection) => {
      if (validation.hasCycle) {
        setEditorError('Cannot auto-layout: resolve circular dependencies first.');
        return;
      }
      const dir = directionOverride || layoutDirection;
      const laidOutTasks = computeDagLayout(draft.tasks, draft.dependencies, dir);
      setDraft((curr) => ({ ...curr, layoutDirection: dir, tasks: laidOutTasks }));
      setTimeout(() => fitView({ padding: 0.22, duration: 350 }), 60);
    },
    [validation.hasCycle, layoutDirection, draft.tasks, draft.dependencies, fitView]
  );

  const handleToggleLayoutDirection = useCallback(() => {
    const nextDir: LayoutDirection = layoutDirection === 'LR' ? 'TB' : 'LR';
    handleAutoLayout(nextDir);
  }, [layoutDirection, handleAutoLayout]);

  const handleModalSubmitTask = useCallback(
    (newTask: TaskDefinition, targetEdge?: { source: string; target: string }) => {
      const res = targetEdge
        ? insertTaskOnEdge(draft, targetEdge.source, targetEdge.target, newTask)
        : addTaskToWorkflow(draft, newTask);

      if (res.error || !res.workflow) {
        setEditorError(res.error || 'Failed to add task.');
        return;
      }

      // Compute clean layout if inserting on edge so nodes do not crowd
      let nextWorkflow = res.workflow;
      if (targetEdge && !validateDag(nextWorkflow.tasks.map((t) => t.id), nextWorkflow.dependencies).hasCycle) {
        nextWorkflow = {
          ...nextWorkflow,
          tasks: computeDagLayout(nextWorkflow.tasks, nextWorkflow.dependencies, layoutDirection),
        };
      }

      setDraft(nextWorkflow);
      setSelectedTaskId(newTask.id);
      setSelectedEdgeId(null);
      setEditorError(null);
      setTimeout(() => fitView({ padding: 0.22, duration: 300 }), 60);
    },
    [draft, layoutDirection, fitView]
  );

  const handleSaveWorkflow = useCallback(async () => {
    if (inspectorDirty) {
      setEditorError('Apply or discard pending changes in the Task Inspector before saving the workflow.');
      return null;
    }
    if (validation.hasCycle) {
      setEditorError(validation.error || 'Resolve circular dependencies before saving.');
      return null;
    }
    setIsSaving(true);
    setEditorError(null);
    try {
      const saved = await onSaveWorkflow(draft);
      setDraft(saved);
      setSaveBanner('Workflow saved');
      setTimeout(() => setSaveBanner(null), 2200);
      return saved;
    } catch (error) {
      setEditorError((error as Error).message);
      return null;
    } finally {
      setIsSaving(false);
    }
  }, [draft, inspectorDirty, validation, onSaveWorkflow]);

  const handleDiscardChanges = useCallback(() => {
    setDraft(workflow);
    setInspectorDirty(false);
    setEditorError(null);
    setSelectedEdgeId(null);
  }, [workflow]);

  // Keyboard shortcut Ctrl+S / Cmd+S to save
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') {
        e.preventDefault();
        if (isDirty) handleSaveWorkflow();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [isDirty, handleSaveWorkflow]);

  const handleResetWorkflow = useCallback(() => {
    setDraft((curr) => ({
      ...curr,
      tasks: curr.tasks.map((t) => ({
        ...t,
        status: 'PENDING',
        errorMessage: undefined,
        executionTimeMs: undefined,
        result: null,
      })),
      lastRunStatus: undefined,
      lastRunDurationMs: undefined,
    }));
    setLogs([]);
  }, []);

  const requiresCsvInput = draft.tasks.some((t) => t.type === 'extract');
  const requiresXlsxInput = draft.tasks.some((t) => t.type === 'xlsx');

  const handleRunWorkflow = useCallback(async () => {
    if (validation.hasCycle || isExecuting) return;
    if (inspectorDirty) {
      setEditorError('Apply pending changes in the Task Inspector before running.');
      return;
    }
    setIsExecuting(true);
    setShowLogs(true);
    setEditorError(null);
    setLogs([]);

    try {
      let workflowToRun = draft;
      if (isDirty) {
        workflowToRun = await onSaveWorkflow(draft);
        setDraft(workflowToRun);
      }
      await api.validateWorkflow(workflowToRun);

      if (requiresCsvInput && !selectedFile) {
        throw new Error('Select a CSV file in the toolbar before running this workflow.');
      }
      if (requiresXlsxInput && !selectedFile) {
        throw new Error('Select an .xlsx workbook in the toolbar before running this workflow.');
      }

      const run = selectedFile
        ? await api.runWorkflowWithFile(workflowToRun.id, selectedFile)
        : await api.runWorkflow(workflowToRun.id);

      const byId = new Map(run.taskRecords.map((record) => [record.taskId, record]));
      const updatedTasks = workflowToRun.tasks.map((task) => {
        const record = byId.get(task.id);
        return record
          ? {
              ...task,
              status: record.status,
              executionTimeMs: record.durationMs,
              errorMessage: record.errorMessage || undefined,
              result: record.result,
            }
          : { ...task, status: 'PENDING' as const };
      });
      const updated: Workflow = {
        ...workflowToRun,
        tasks: updatedTasks,
        lastRunStatus: run.status,
        lastRunDurationMs: run.durationMs,
        updatedAt: run.endTime ?? new Date().toISOString(),
      };
      setDraft(updated);
      onNewRunCreated(run);
      setLogs(run.logs);
    } catch (error) {
      const msg = (error as Error).message;
      setEditorError(msg);
      setLogs([
        {
          id: 'error-' + Date.now(),
          timestamp: new Date().toISOString(),
          level: 'ERROR',
          message: msg,
        },
      ]);
    } finally {
      setIsExecuting(false);
    }
  }, [
    validation.hasCycle,
    isExecuting,
    inspectorDirty,
    draft,
    isDirty,
    onSaveWorkflow,
    requiresCsvInput,
    requiresXlsxInput,
    selectedFile,
    onNewRunCreated,
  ]);

  const selectedTask = draft.tasks.find((t) => t.id === selectedTaskId);
  const selectedEdge = draft.dependencies.find((d) => d.id === selectedEdgeId);

  return (
    <div className="flex-1 min-h-0 flex flex-col overflow-hidden bg-forge-bg">
      {/* Dedicated Editor Action Bar (no overlap with canvas controls or inspector) */}
      <div className="px-4 py-2 border-b border-forge-border bg-forge-surface flex flex-wrap items-center justify-between gap-2 shrink-0">
        <div className="flex items-center gap-2.5 min-w-0">
          <span className="text-xs font-semibold text-forge-text truncate max-w-[200px]">
            {draft.name}
          </span>
          {isDirty ? (
            <span className="px-2 py-0.5 rounded bg-amber-500/15 border border-amber-500/40 text-[10px] font-mono text-amber-300">
              Unsaved changes
            </span>
          ) : saveBanner ? (
            <span className="px-2 py-0.5 rounded bg-emerald-500/15 border border-emerald-500/40 text-[10px] font-mono text-emerald-300 flex items-center gap-1">
              <CheckCircle2 className="w-3 h-3" />
              {saveBanner}
            </span>
          ) : (
            <span className="px-2 py-0.5 rounded bg-forge-bg border border-forge-border text-[10px] font-mono text-forge-textDim">
              Synced
            </span>
          )}

          {validation.hasCycle ? (
            <span className="px-2 py-0.5 rounded bg-amber-500/10 border border-amber-500/30 text-[10px] font-mono text-amber-400 flex items-center gap-1">
              <AlertCircle className="w-3 h-3" />
              Cycle detected
            </span>
          ) : (
            <span className="hidden sm:inline-flex px-2 py-0.5 rounded bg-emerald-500/10 border border-emerald-500/30 text-[10px] font-mono text-emerald-400 items-center gap-1">
              <CheckCircle2 className="w-3 h-3" />
              DAG valid
            </span>
          )}
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {(requiresCsvInput || requiresXlsxInput) && (
            <label className="flex items-center gap-2 px-2.5 py-1 rounded bg-forge-bg border border-forge-border hover:border-forge-borderHighlight text-[11px] text-forge-textMuted cursor-pointer">
              <Upload className="w-3.5 h-3.5 text-forge-accent shrink-0" />
              <span className="font-mono truncate max-w-[160px]">
                {inputName
                  ? `${inputName} (${inputSizeLabel})`
                  : requiresXlsxInput
                  ? 'Select .xlsx file'
                  : 'Select CSV file'}
              </span>
              <input
                ref={fileInputRef}
                type="file"
                accept={requiresXlsxInput ? '.xlsx' : '.csv,text/csv'}
                className="sr-only"
                onChange={(event) => {
                  const file = event.target.files?.[0];
                  if (file) {
                    setSelectedFile(file);
                    setInputName(file.name);
                    setInputSizeLabel(
                      file.size >= 1024 * 1024
                        ? `${(file.size / (1024 * 1024)).toFixed(1)} MB`
                        : `${Math.max(1, Math.round(file.size / 1024))} KB`
                    );
                    setEditorError(null);
                  }
                }}
              />
            </label>
          )}

          {isDirty && (
            <button
              type="button"
              onClick={handleDiscardChanges}
              disabled={isSaving || isExecuting}
              className="flex items-center gap-1 px-2.5 py-1 rounded bg-forge-bg hover:bg-forge-surfaceHover border border-forge-border text-xs text-forge-textMuted hover:text-forge-text disabled:opacity-50"
            >
              <Undo2 className="w-3.5 h-3.5" />
              <span>Discard</span>
            </button>
          )}

          <button
            type="button"
            onClick={handleSaveWorkflow}
            disabled={!isDirty || isSaving || isExecuting}
            className="flex items-center gap-1.5 px-2.5 py-1 rounded bg-forge-panel hover:bg-forge-surfaceHover border border-forge-border text-xs text-forge-text font-medium disabled:opacity-40 transition-colors"
            title="Save workflow (Ctrl+S)"
          >
            <Save className="w-3.5 h-3.5 text-forge-accent" />
            <span>{isSaving ? 'Saving...' : 'Save'}</span>
          </button>

          <button
            type="button"
            onClick={handleResetWorkflow}
            disabled={isExecuting}
            className="flex items-center gap-1 px-2.5 py-1 rounded bg-forge-panel hover:bg-forge-surfaceHover border border-forge-border text-xs text-forge-textMuted hover:text-forge-text disabled:opacity-50"
            title="Reset task statuses to PENDING"
          >
            <RotateCcw className="w-3.5 h-3.5" />
            <span className="hidden md:inline">Reset</span>
          </button>

          <button
            type="button"
            onClick={handleRunWorkflow}
            disabled={isExecuting || validation.hasCycle || draft.tasks.length === 0}
            className="flex items-center gap-1.5 px-3 py-1 rounded bg-emerald-600 hover:bg-emerald-500 text-white text-xs font-medium disabled:opacity-40 transition-colors"
          >
            <Play className="w-3 h-3 fill-current" />
            <span>{isExecuting ? 'Running...' : 'Run Workflow'}</span>
          </button>
        </div>
      </div>

      {/* Inline Actionable Error Banner */}
      {editorError && (
        <div className="px-4 py-2 bg-rose-950/60 border-b border-rose-500/40 flex items-center justify-between gap-2 text-xs text-rose-200 shrink-0">
          <div className="flex items-center gap-2 font-mono text-[11px]">
            <AlertCircle className="w-3.5 h-3.5 text-rose-400 shrink-0" />
            <span>{editorError}</span>
          </div>
          <button
            type="button"
            onClick={() => setEditorError(null)}
            className="p-0.5 text-rose-300 hover:text-white"
          >
            <X className="w-3.5 h-3.5" />
          </button>
        </div>
      )}

      {/* Workspace Split: Canvas + Docked Right Inspector */}
      <div className="flex-1 min-h-0 min-w-0 flex overflow-hidden relative">
        <div className="flex-1 min-h-0 min-w-0 relative h-full">
          <EditorToolbar
            onAddTask={() => setModalState({ open: true, mode: 'add', initialEdge: null })}
            onInsertBetween={() =>
              setModalState({
                open: true,
                mode: 'insert',
                initialEdge: selectedEdge
                  ? { source: selectedEdge.source, target: selectedEdge.target }
                  : null,
              })
            }
            canInsertBetween={draft.dependencies.length > 0}
            onAutoLayout={() => handleAutoLayout()}
            layoutDirection={layoutDirection}
            onToggleLayoutDirection={handleToggleLayoutDirection}
            onZoomIn={() => zoomIn({ duration: 200 })}
            onZoomOut={() => zoomOut({ duration: 200 })}
            onFitView={() => fitView({ padding: 0.25, duration: 300 })}
            onResetView={() => fitView({ padding: 0.25, maxZoom: 1, duration: 300 })}
            showMinimap={showMinimap}
            onToggleMinimap={() => setShowMinimap(!showMinimap)}
            showLogs={showLogs}
            onToggleLogs={() => setShowLogs(!showLogs)}
            taskCount={draft.tasks.length}
            topologicalOrder={validation.topologicalOrder}
            hasCycle={validation.hasCycle}
          />

          {/* Selected Edge Action Pill */}
          {selectedEdge && (
            <div className="absolute bottom-4 left-1/2 -translate-x-1/2 z-20 flex items-center gap-2 px-3 py-1.5 rounded-md bg-forge-surface/95 border border-forge-accent shadow-xl text-xs">
              <span className="font-mono text-[11px] text-forge-text">
                Edge: {selectedEdge.source} → {selectedEdge.target}
              </span>
              <button
                type="button"
                onClick={() => handleOpenInsertModalForEdge(selectedEdge.source, selectedEdge.target)}
                className="flex items-center gap-1 px-2 py-0.5 rounded bg-emerald-600/20 border border-emerald-500/40 text-emerald-300 hover:bg-emerald-600/30 text-[11px]"
              >
                <GitCommitHorizontal className="w-3 h-3" />
                <span>Insert Task Here</span>
              </button>
              <button
                type="button"
                onClick={() => handleRemoveDependency(selectedEdge.source, selectedEdge.target)}
                className="flex items-center gap-1 px-2 py-0.5 rounded bg-rose-600/20 border border-rose-500/40 text-rose-300 hover:bg-rose-600/30 text-[11px]"
              >
                <Trash2 className="w-3 h-3" />
                <span>Disconnect</span>
              </button>
            </div>
          )}

          {/* Circular Dependency Warning Banner */}
          {validation.hasCycle && (
            <div className="absolute top-16 left-3 z-20 max-w-md p-3 rounded-md bg-amber-950/90 border border-amber-500/60 text-amber-200 text-xs shadow-2xl">
              <div className="font-semibold flex items-center gap-1.5 text-amber-400 font-mono">
                <span>Circular Dependency Detected</span>
              </div>
              <div className="mt-1 font-mono text-[11px] text-amber-300/90 break-words">
                {validation.error}
              </div>
            </div>
          )}

          {/* Empty Graph State */}
          {draft.tasks.length === 0 && (
            <div className="absolute inset-0 z-10 flex items-center justify-center pointer-events-none">
              <div className="pointer-events-auto p-6 rounded-lg bg-forge-surface/90 border border-forge-border text-center max-w-sm space-y-3 shadow-2xl">
                <div className="text-xs font-semibold text-forge-text">Empty Workflow Graph</div>
                <p className="text-[11px] text-forge-textMuted">
                  Add your first task node (such as CSV Input, XLSX Input, or HTTP Request) to build an execution pipeline.
                </p>
                <button
                  type="button"
                  onClick={() => setModalState({ open: true, mode: 'add', initialEdge: null })}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded bg-forge-accent hover:bg-forge-accentHover text-white text-xs font-medium"
                >
                  <Plus className="w-3.5 h-3.5" />
                  <span>Add First Task</span>
                </button>
              </div>
            </div>
          )}

          <ReactFlow
            nodes={nodes}
            edges={edges}
            onNodesChange={onNodesChange}
            onEdgesChange={onEdgesChange}
            onConnect={onConnect}
            onNodeClick={onNodeClick}
            onEdgeClick={onEdgeClick}
            onPaneClick={onPaneClick}
            onNodeDragStop={handleNodeDragStop}
            nodeTypes={nodeTypes}
            edgeTypes={edgeTypes}
            fitView
            fitViewOptions={{ padding: 0.25 }}
            minZoom={0.2}
            maxZoom={2.0}
            style={{ width: '100%', height: '100%' }}
            className="bg-forge-bg"
          >
            <Background variant={BackgroundVariant.Dots} gap={24} size={1.2} color="#23272d" />
            {showMinimap && (
              <MiniMap
                position="bottom-left"
                nodeColor="#23272d"
                nodeStrokeColor="#3b424c"
                nodeStrokeWidth={2}
                maskColor="rgba(12, 13, 15, 0.7)"
                style={{ width: 150, height: 95 }}
              />
            )}
          </ReactFlow>
        </div>

        {/* Docked Inspector (never overlays or hides graph nodes) */}
        {selectedTask && (
          <TaskInspector
            task={selectedTask}
            allTasks={draft.tasks}
            incomingDependencies={getPrerequisites(selectedTask.id, draft.dependencies)}
            outgoingDependencies={getDependents(selectedTask.id, draft.dependencies)}
            onUpdateTask={handleUpdateTask}
            onDeleteTask={handleRequestDeleteTask}
            onAddDependency={handleAddDependency}
            onRemoveDependency={handleRemoveDependency}
            onClose={() => {
              if (guardInspectorSwitch()) setSelectedTaskId(null);
            }}
            onSelectTaskById={(id) => {
              if (guardInspectorSwitch()) setSelectedTaskId(id);
            }}
            onDirtyChange={setInspectorDirty}
          />
        )}
      </div>

      {/* Bottom Execution Log Console Drawer */}
      <ExecutionLogDrawer
        logs={logs}
        isOpen={showLogs}
        onClose={() => setShowLogs(false)}
        onClearLogs={() => setLogs([])}
        isExecuting={isExecuting}
      />

      {/* Add / Insert Task Modal */}
      <AddTaskModal
        isOpen={modalState.open}
        mode={modalState.mode}
        onClose={() => setModalState({ open: false, mode: 'add', initialEdge: null })}
        onAddTask={handleModalSubmitTask}
        existingTaskIds={draft.tasks.map((t) => t.id)}
        tasks={draft.tasks}
        dependencies={draft.dependencies}
        initialEdge={modalState.initialEdge}
      />

      {/* Explicit Task Removal Policy Modal for intermediate tasks */}
      {pendingDeleteTaskId && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/65 backdrop-blur-sm p-4">
          <div className="w-full max-w-md bg-forge-surface border border-forge-border rounded-lg shadow-2xl p-4 space-y-3 text-xs">
            <h3 className="text-sm font-semibold text-forge-text">Remove Connected Task</h3>
            <p className="text-forge-textMuted leading-relaxed">
              Task <span className="font-mono text-forge-text">{pendingDeleteTaskId}</span> has both incoming prerequisites and outgoing dependents. Choose how dependencies should be resolved:
            </p>
            <div className="space-y-2 pt-1">
              <button
                type="button"
                onClick={() => handleConfirmDeleteTask('bridge')}
                className="w-full px-3 py-2 rounded bg-forge-accent hover:bg-forge-accentHover text-white font-medium text-left"
              >
                Bypass &amp; Reconnect Dependencies (Recommended)
                <span className="block text-[10px] text-white/80 font-normal mt-0.5">
                  Connects upstream tasks directly to downstream tasks so the pipeline stays intact.
                </span>
              </button>
              <button
                type="button"
                onClick={() => handleConfirmDeleteTask('disconnect')}
                className="w-full px-3 py-2 rounded bg-rose-600/20 hover:bg-rose-600/30 border border-rose-500/40 text-rose-200 font-medium text-left"
              >
                Delete Task &amp; Disconnect Edges
                <span className="block text-[10px] text-rose-200/80 font-normal mt-0.5">
                  Removes the task and breaks all edges connected to it.
                </span>
              </button>
              <button
                type="button"
                onClick={() => setPendingDeleteTaskId(null)}
                className="w-full px-3 py-1.5 rounded bg-forge-panel hover:bg-forge-surfaceHover border border-forge-border text-forge-textMuted"
              >
                Cancel
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

export const WorkflowEditor: React.FC<WorkflowEditorInnerProps> = (props) => {
  return (
    <ReactFlowProvider>
      <WorkflowEditorInner {...props} />
    </ReactFlowProvider>
  );
};
