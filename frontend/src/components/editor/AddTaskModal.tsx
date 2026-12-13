import React, { useEffect, useState } from 'react';
import { X, Plus, Terminal, GitCommitHorizontal } from 'lucide-react';
import { Dependency, TaskDefinition } from '../../types/workflow';
import { TASK_CATALOG, SUPPORTED_TEMPLATE_IDS } from '../../data/taskCatalog';

interface AddTaskModalProps {
  isOpen: boolean;
  mode?: 'add' | 'insert';
  onClose: () => void;
  onAddTask: (task: TaskDefinition, targetEdge?: { source: string; target: string }) => void;
  existingTaskIds: string[];
  tasks?: TaskDefinition[];
  dependencies?: Dependency[];
  initialEdge?: { source: string; target: string } | null;
}

export const AddTaskModal: React.FC<AddTaskModalProps> = ({
  isOpen,
  mode = 'add',
  onClose,
  onAddTask,
  existingTaskIds,
  tasks = [],
  dependencies = [],
  initialEdge = null,
}) => {
  const defaultTemplateId = mode === 'insert' ? 'tpl-csv-transform' : TASK_CATALOG[0].id;
  const [selectedTemplateId, setSelectedTemplateId] = useState<string>(defaultTemplateId);
  const [taskId, setTaskId] = useState('');
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [selectedEdgeKey, setSelectedEdgeKey] = useState<string>('');
  const [error, setError] = useState<string | null>(null);

  const uniqueTaskId = (type: string) => {
    let id = '';
    do {
      id = `${type}-${crypto.randomUUID().slice(0, 8)}`;
    } while (existingTaskIds.includes(id));
    return id;
  };

  useEffect(() => {
    if (!isOpen) return;
    const preferredId = mode === 'insert' ? 'tpl-csv-transform' : TASK_CATALOG[0].id;
    const template = TASK_CATALOG.find((item) => item.id === preferredId) ?? TASK_CATALOG[0];
    setSelectedTemplateId(template.id);
    setTaskId(uniqueTaskId(template.type));
    setName(template.name);
    setDescription(template.description);
    if (mode === 'insert') {
      if (initialEdge) {
        setSelectedEdgeKey(`${initialEdge.source}:::${initialEdge.target}`);
      } else if (dependencies.length === 1) {
        setSelectedEdgeKey(`${dependencies[0].source}:::${dependencies[0].target}`);
      } else {
        setSelectedEdgeKey('');
      }
    } else {
      setSelectedEdgeKey('');
    }
    setError(null);
  }, [isOpen, mode, initialEdge, dependencies]);

  if (!isOpen) return null;

  const taskName = (id: string) => tasks.find((t) => t.id === id)?.name || id;

  const handleTemplateChange = (tplId: string) => {
    setSelectedTemplateId(tplId);
    const tpl = TASK_CATALOG.find((t) => t.id === tplId);
    if (tpl) {
      setName(tpl.name);
      setDescription(tpl.description);
      setTaskId(uniqueTaskId(tpl.type));
      setError(null);
    }
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const tpl = TASK_CATALOG.find((t) => t.id === selectedTemplateId) || TASK_CATALOG[0];
    const cleanId =
      taskId
        .trim()
        .toLowerCase()
        .replace(/[^a-z0-9_-]+/g, '-')
        .replace(/^-+|-+$/g, '') || uniqueTaskId(tpl.type);
    const cleanName = name.trim();

    let edgeToInsert: { source: string; target: string } | undefined;
    if (mode === 'insert') {
      if (!selectedEdgeKey) {
        setError('Please select which dependency edge (Source → Target) to insert this task between.');
        return;
      }
      const [source, target] = selectedEdgeKey.split(':::');
      if (!source || !target) {
        setError('Invalid dependency edge selected.');
        return;
      }
      edgeToInsert = { source, target };
    }

    if (!cleanId) {
      setError('Task ID cannot be empty');
      return;
    }
    if (!/^[a-z0-9_-]{1,100}$/.test(cleanId)) {
      setError('Task ID must use letters, digits, underscores, or hyphens (maximum 100 characters)');
      return;
    }
    if (existingTaskIds.includes(cleanId)) {
      setError(`Task ID '${cleanId}' already exists in this workflow`);
      return;
    }
    if (!cleanName) {
      setError('Task Name cannot be empty');
      return;
    }

    const newTask: TaskDefinition = {
      id: cleanId,
      name: cleanName,
      type: tpl.type,
      description: description.trim() || tpl.description,
      status: 'PENDING',
      config: { ...tpl.defaultConfig },
      position: {
        x: 300 + (existingTaskIds.length % 4) * 80,
        y: 160 + (existingTaskIds.length % 3) * 80,
      },
    };

    onAddTask(newTask, edgeToInsert);
    onClose();
    setTaskId('');
    setName('');
    setDescription('');
    setSelectedEdgeKey('');
    setError(null);
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-sm p-4 select-none">
      <div className="w-full max-w-lg bg-forge-surface border border-forge-border rounded-lg shadow-2xl overflow-hidden animate-in fade-in zoom-in-95 duration-100">
        <div className="flex items-center justify-between px-4 py-3 border-b border-forge-border bg-forge-panel">
          <div className="flex items-center gap-2">
            {mode === 'insert' ? (
              <GitCommitHorizontal className="w-4 h-4 text-emerald-400" />
            ) : (
              <Plus className="w-4 h-4 text-forge-accent" />
            )}
            <h3 className="text-xs font-semibold text-forge-text font-sans">
              {mode === 'insert' ? 'Insert Task Between Connected Nodes' : 'Add Task to Workflow'}
            </h3>
          </div>
          <button
            onClick={onClose}
            type="button"
            className="p-1 rounded text-forge-textMuted hover:text-forge-text transition-colors"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <form onSubmit={handleSubmit} className="p-4 space-y-4 text-xs">
          {error && (
            <div className="p-2.5 rounded bg-rose-500/10 border border-rose-500/30 text-rose-400 font-mono text-[11px]">
              {error}
            </div>
          )}

          {mode === 'insert' && (
            <div className="p-3 rounded bg-forge-bg border border-forge-border space-y-1.5">
              <label className="block text-[11px] font-mono uppercase tracking-wider text-forge-textDim">
                Target Dependency Edge <span className="text-rose-400">*</span>
              </label>
              <select
                value={selectedEdgeKey}
                onChange={(e) => {
                  setSelectedEdgeKey(e.target.value);
                  setError(null);
                }}
                className="w-full px-2.5 py-1.5 rounded bg-forge-surface border border-forge-border text-xs text-forge-text font-mono focus:border-forge-accent outline-none"
              >
                <option value="">Select edge (Source → Target)...</option>
                {dependencies.map((d) => (
                  <option key={d.id} value={`${d.source}:::${d.target}`}>
                    {taskName(d.source)} [{d.source}] → {taskName(d.target)} [{d.target}]
                  </option>
                ))}
              </select>
              <div className="text-[10px] text-forge-textDim">
                Replaces the direct edge with Source → New Task → Target while preserving all other branches.
              </div>
            </div>
          )}

          <div>
            <label className="block text-[11px] font-mono uppercase tracking-wider text-forge-textDim mb-1.5">
              Select Task Type
            </label>
            <div className="grid grid-cols-2 gap-2 max-h-48 overflow-y-auto p-1 bg-forge-bg border border-forge-border rounded">
              {TASK_CATALOG.filter((tpl) => SUPPORTED_TEMPLATE_IDS.has(tpl.id)).map((tpl) => (
                <button
                  type="button"
                  key={tpl.id}
                  onClick={() => handleTemplateChange(tpl.id)}
                  className={`flex items-start gap-2 p-2 rounded text-left border transition-all ${
                    selectedTemplateId === tpl.id
                      ? 'bg-forge-surface border-forge-accent text-forge-text'
                      : 'bg-transparent border-transparent text-forge-textMuted hover:bg-forge-surfaceHover hover:text-forge-text'
                  }`}
                >
                  <div className="p-1 rounded bg-forge-panel border border-forge-border shrink-0 mt-0.5">
                    <Terminal className="w-3.5 h-3.5 text-forge-accent" />
                  </div>
                  <div className="truncate">
                    <div className="font-medium text-xs truncate">{tpl.name}</div>
                    <div className="font-mono text-[10px] text-forge-textDim capitalize">
                      {tpl.type} • {tpl.category}
                    </div>
                  </div>
                </button>
              ))}
            </div>
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-[11px] font-mono uppercase tracking-wider text-forge-textDim mb-1">
                Task Name <span className="text-rose-400">*</span>
              </label>
              <input
                type="text"
                placeholder="e.g. Normalize Columns"
                value={name}
                onChange={(e) => setName(e.target.value)}
                className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text focus:border-forge-accent outline-none font-sans"
              />
            </div>

            <div>
              <label className="block text-[11px] font-mono uppercase tracking-wider text-forge-textDim mb-1">
                Unique Task ID <span className="text-rose-400">*</span>
              </label>
              <input
                type="text"
                placeholder="e.g. transform-1"
                value={taskId}
                onChange={(e) => setTaskId(e.target.value)}
                className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text focus:border-forge-accent outline-none font-mono"
              />
            </div>
          </div>

          <div>
            <label className="block text-[11px] font-mono uppercase tracking-wider text-forge-textDim mb-1">
              Description
            </label>
            <input
              type="text"
              placeholder="Briefly describe what this task executes..."
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text focus:border-forge-accent outline-none font-sans"
            />
          </div>

          <div className="pt-3 border-t border-forge-border flex items-center justify-end gap-2">
            <button
              type="button"
              onClick={onClose}
              className="px-3 py-1.5 rounded bg-forge-surface hover:bg-forge-surfaceHover border border-forge-border text-xs text-forge-textMuted hover:text-forge-text transition-colors"
            >
              Cancel
            </button>
            <button
              type="submit"
              className="px-3.5 py-1.5 rounded bg-forge-accent hover:bg-forge-accentHover text-white text-xs font-medium transition-colors"
            >
              {mode === 'insert' ? 'Insert Task on Edge' : 'Insert Node'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
};
