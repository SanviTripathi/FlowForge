import React, { useState, useEffect, useMemo } from 'react';
import {
  X,
  Trash2,
  ArrowLeft,
  ArrowRight,
  Plus,
  Check,
  ExternalLink,
  Code,
  Sliders,
  AlertTriangle,
} from 'lucide-react';
import { TaskConfig, TaskDefinition, TaskRule, TaskType } from '../../types/workflow';
import { TASK_CATALOG } from '../../data/taskCatalog';
import { StatusBadge } from '../common/StatusBadge';
import { formatDuration } from '../../utils/formatters';
import { TASK_ID_REGEX } from '../../utils/graphMutations';

interface TaskInspectorProps {
  task: TaskDefinition;
  allTasks: TaskDefinition[];
  incomingDependencies: string[];
  outgoingDependencies: string[];
  onUpdateTask: (previousId: string, updated: TaskDefinition) => string | null;
  onDeleteTask: (taskId: string) => void;
  onAddDependency: (upstreamId: string, downstreamId: string) => void;
  onRemoveDependency: (upstreamId: string, downstreamId: string) => void;
  onClose: () => void;
  onSelectTaskById: (taskId: string) => void;
  onDirtyChange?: (dirty: boolean) => void;
}

const VALIDATE_OPS = [
  'required',
  'number',
  'integer',
  'positiveNumber',
  'min',
  'max',
  'minLength',
  'maxLength',
  'matches',
  'oneOf',
  'email',
  'date',
] as const;

const TRANSFORM_OPS = [
  'trim',
  'uppercase',
  'lowercase',
  'copy',
  'rename',
  'select',
  'reorder',
  'default',
  'cast',
  'filter',
  'derive',
] as const;

const SUPPORTED_KEYS_BY_TYPE: Record<string, Set<string>> = {
  extract: new Set(['endpoint']),
  xlsx: new Set(['endpoint', 'sheetName', 'sheetIndex', 'headerRow']),
  validate: new Set(['rules', 'onInvalidRow']),
  transform: new Set(['rules']),
  load: new Set(['endpoint']),
  http: new Set(['url', 'method', 'headers', 'queryParams', 'body', 'timeoutMs', 'retries', 'retryDelayMs']),
};

export const TaskInspector: React.FC<TaskInspectorProps> = ({
  task,
  allTasks,
  incomingDependencies,
  outgoingDependencies,
  onUpdateTask,
  onDeleteTask,
  onAddDependency,
  onRemoveDependency,
  onClose,
  onSelectTaskById,
  onDirtyChange,
}) => {
  const [taskIdInput, setTaskIdInput] = useState(task.id);
  const [name, setName] = useState(task.name);
  const [description, setDescription] = useState(task.description);
  const [type, setType] = useState<TaskType>(task.type);

  // Common / endpoint / xlsx fields
  const [endpointValue, setEndpointValue] = useState('');
  const [sheetName, setSheetName] = useState('');
  const [sheetIndex, setSheetIndex] = useState('1');
  const [headerRow, setHeaderRow] = useState('1');
  const [onInvalidRow, setOnInvalidRow] = useState<'reject' | 'fail'>('reject');

  // Rules (structured + JSON mode)
  const [rules, setRules] = useState<TaskRule[]>([]);
  const [rulesJson, setRulesJson] = useState('[]');
  const [editorMode, setEditorMode] = useState<'form' | 'json'>('form');

  // HTTP structured fields + JSON mode
  const [httpUrl, setHttpUrl] = useState('https://httpbin.org/get');
  const [httpMethod, setHttpMethod] = useState('GET');
  const [httpTimeoutMs, setHttpTimeoutMs] = useState('5000');
  const [httpRetries, setHttpRetries] = useState('0');
  const [httpRetryDelayMs, setHttpRetryDelayMs] = useState('250');
  const [httpHeadersJson, setHttpHeadersJson] = useState('{}');
  const [httpQueryParamsJson, setHttpQueryParamsJson] = useState('{}');
  const [httpBody, setHttpBody] = useState('');
  const [httpConfigJson, setHttpConfigJson] = useState('{}');

  const [configError, setConfigError] = useState<string | null>(null);
  const [selectedPrereqToAdd, setSelectedPrereqToAdd] = useState('');
  const [isSaved, setIsSaved] = useState(false);
  const [formDirty, setFormDirty] = useState(false);

  const unsupportedKeys = useMemo(() => {
    const allowed = SUPPORTED_KEYS_BY_TYPE[type];
    if (!allowed) return Object.keys(task.config || {});
    return Object.keys(task.config || {}).filter((k) => !allowed.has(k));
  }, [task.config, type]);

  useEffect(() => {
    setTaskIdInput(task.id);
    setName(task.name);
    setDescription(task.description);
    setType(task.type);
    setEndpointValue(
      task.config.endpoint ||
        (task.type === 'load' ? 'local://outputs' : task.type === 'extract' || task.type === 'xlsx' ? 'local://upload' : '')
    );
    setSheetName(task.config.sheetName || '');
    setSheetIndex(String(task.config.sheetIndex ?? 1));
    setHeaderRow(String(task.config.headerRow ?? 1));
    setOnInvalidRow(task.config.onInvalidRow === 'fail' ? 'fail' : 'reject');

    const initialRules = Array.isArray(task.config.rules) ? task.config.rules : [];
    setRules(initialRules);
    setRulesJson(JSON.stringify(initialRules, null, 2));

    setHttpUrl(task.config.url || 'https://httpbin.org/get');
    setHttpMethod(task.config.method || 'GET');
    setHttpTimeoutMs(String(task.config.timeoutMs ?? 5000));
    setHttpRetries(String(task.config.retries ?? 0));
    setHttpRetryDelayMs(String(task.config.retryDelayMs ?? 250));
    setHttpHeadersJson(JSON.stringify(task.config.headers ?? {}, null, 2));
    setHttpQueryParamsJson(JSON.stringify(task.config.queryParams ?? {}, null, 2));
    setHttpBody(task.config.body ?? '');
    setHttpConfigJson(JSON.stringify(task.config, null, 2));

    setConfigError(null);
    setFormDirty(false);
    onDirtyChange?.(false);
  }, [task]);

  const markDirty = () => {
    if (!formDirty) {
      setFormDirty(true);
      onDirtyChange?.(true);
    }
  };

  const buildConfigFromState = (): { config?: TaskConfig; error?: string } => {
    if (type === 'extract') {
      const val = endpointValue.trim() || 'local://upload';
      if (val !== 'local://upload') {
        return { error: "CSV extract source must be 'local://upload'." };
      }
      return { config: { endpoint: val } };
    }
    if (type === 'load') {
      const val = endpointValue.trim() || 'local://outputs';
      if (!val.startsWith('local://')) {
        return { error: "CSV load destination must start with 'local://' (e.g. local://outputs)." };
      }
      return { config: { endpoint: val } };
    }
    if (type === 'xlsx') {
      const idx = Number.parseInt(sheetIndex, 10);
      const hdr = Number.parseInt(headerRow, 10);
      if (Number.isNaN(idx) || idx < 1) return { error: 'Sheet index must be >= 1.' };
      if (Number.isNaN(hdr) || hdr < 1) return { error: 'Header row must be >= 1.' };
      const cfg: TaskConfig = {
        endpoint: 'local://upload',
        sheetIndex: idx,
        headerRow: hdr,
      };
      if (sheetName.trim()) cfg.sheetName = sheetName.trim();
      return { config: cfg };
    }
    if (type === 'validate' || type === 'transform') {
      let parsedRules: TaskRule[];
      if (editorMode === 'json') {
        try {
          const parsed = JSON.parse(rulesJson);
          if (!Array.isArray(parsed)) return { error: 'Rules must be a JSON array.' };
          parsedRules = parsed;
        } catch (e) {
          return { error: `Invalid rules JSON: ${(e as Error).message}` };
        }
      } else {
        parsedRules = rules.map((r) => cleanRule(r));
      }
      if (type === 'validate') {
        return { config: { onInvalidRow, rules: parsedRules } };
      }
      return { config: { rules: parsedRules } };
    }
    if (type === 'http') {
      if (editorMode === 'json') {
        try {
          const parsed: unknown = JSON.parse(httpConfigJson);
          if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
            return { error: 'HTTP configuration must be a JSON object.' };
          }
          return { config: parsed as TaskConfig };
        } catch (e) {
          return { error: `Invalid HTTP JSON: ${(e as Error).message}` };
        }
      }
      if (!httpUrl.trim()) return { error: 'HTTP URL is required.' };
      const timeout = Number.parseInt(httpTimeoutMs, 10);
      const retries = Number.parseInt(httpRetries, 10);
      const retryDelay = Number.parseInt(httpRetryDelayMs, 10);
      if (Number.isNaN(timeout) || timeout < 100 || timeout > 120000) {
        return { error: 'Timeout (ms) must be between 100 and 120000.' };
      }
      if (Number.isNaN(retries) || retries < 0 || retries > 5) {
        return { error: 'Retries must be between 0 and 5.' };
      }
      if (Number.isNaN(retryDelay) || retryDelay < 0 || retryDelay > 30000) {
        return { error: 'Retry delay (ms) must be between 0 and 30000.' };
      }
      let headersObj: Record<string, string> = {};
      let queryObj: Record<string, string> = {};
      try {
        headersObj = JSON.parse(httpHeadersJson || '{}');
        queryObj = JSON.parse(httpQueryParamsJson || '{}');
      } catch (e) {
        return { error: `Headers/Query JSON error: ${(e as Error).message}` };
      }
      const cfg: TaskConfig = {
        url: httpUrl.trim(),
        method: httpMethod,
        headers: headersObj,
        queryParams: queryObj,
        timeoutMs: timeout,
        retries,
        retryDelayMs: retryDelay,
      };
      if (httpBody && !['GET', 'HEAD'].includes(httpMethod)) {
        cfg.body = httpBody;
      }
      return { config: cfg };
    }
    return { error: `Task type '${type}' is unsupported by the runtime.` };
  };

  const handleSave = () => {
    const cleanId = taskIdInput.trim();
    if (!TASK_ID_REGEX.test(cleanId)) {
      setConfigError('Task ID must use 1-100 letters, digits, underscores, or hyphens.');
      return;
    }
    if (!name.trim()) {
      setConfigError('Task Name cannot be empty.');
      return;
    }
    const { config, error } = buildConfigFromState();
    if (error || !config) {
      setConfigError(error || 'Invalid configuration.');
      return;
    }

    const updateError = onUpdateTask(task.id, {
      ...task,
      id: cleanId,
      name: name.trim(),
      description: description.trim(),
      type,
      config,
    });
    if (updateError) {
      setConfigError(updateError);
      return;
    }

    setConfigError(null);
    setFormDirty(false);
    onDirtyChange?.(false);
    setIsSaved(true);
    setTimeout(() => setIsSaved(false), 1500);
  };

  const handleSwitchMode = (nextMode: 'form' | 'json') => {
    if (nextMode === editorMode) return;
    if (nextMode === 'json') {
      if (type === 'validate' || type === 'transform') {
        setRulesJson(JSON.stringify(rules.map(cleanRule), null, 2));
      } else if (type === 'http') {
        const { config } = buildConfigFromState();
        if (config) setHttpConfigJson(JSON.stringify(config, null, 2));
      }
    } else {
      if (type === 'validate' || type === 'transform') {
        try {
          const parsed = JSON.parse(rulesJson);
          if (Array.isArray(parsed)) setRules(parsed);
        } catch {
          setConfigError('Fix invalid JSON before switching to form view.');
          return;
        }
      } else if (type === 'http') {
        try {
          const parsed = JSON.parse(httpConfigJson);
          if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
            setHttpUrl(parsed.url || '');
            setHttpMethod(parsed.method || 'GET');
            setHttpTimeoutMs(String(parsed.timeoutMs ?? 5000));
            setHttpRetries(String(parsed.retries ?? 0));
            setHttpRetryDelayMs(String(parsed.retryDelayMs ?? 250));
            setHttpHeadersJson(JSON.stringify(parsed.headers ?? {}, null, 2));
            setHttpQueryParamsJson(JSON.stringify(parsed.queryParams ?? {}, null, 2));
            setHttpBody(parsed.body ?? '');
          }
        } catch {
          setConfigError('Fix invalid HTTP JSON before switching to form view.');
          return;
        }
      }
    }
    setConfigError(null);
    setEditorMode(nextMode);
  };

  const handleTypeChange = (nextType: TaskType) => {
    setType(nextType);
    setConfigError(null);
    markDirty();
    if (nextType === 'http' && task.type !== 'http') {
      const template = TASK_CATALOG.find((item) => item.type === 'http');
      setHttpConfigJson(JSON.stringify(template?.defaultConfig ?? {}, null, 2));
    }
    if (nextType === 'extract' || nextType === 'xlsx') setEndpointValue('local://upload');
    if (nextType === 'load') setEndpointValue('local://outputs');
    if (nextType === 'validate' || nextType === 'transform') {
      setRules([]);
      setRulesJson('[]');
    }
  };

  const addRule = () => {
    markDirty();
    const nextRule: TaskRule =
      type === 'validate'
        ? { operation: 'required', column: '' }
        : { operation: 'trim', column: '' };
    const next = [...rules, nextRule];
    setRules(next);
    setRulesJson(JSON.stringify(next, null, 2));
  };

  const updateRule = (idx: number, patch: Partial<TaskRule>) => {
    markDirty();
    const next = rules.map((r, i) => (i === idx ? { ...r, ...patch } : r));
    setRules(next);
    setRulesJson(JSON.stringify(next, null, 2));
  };

  const removeRule = (idx: number) => {
    markDirty();
    const next = rules.filter((_, i) => i !== idx);
    setRules(next);
    setRulesJson(JSON.stringify(next, null, 2));
  };

  const availablePrereqs = allTasks.filter(
    (t) => t.id !== task.id && !incomingDependencies.includes(t.id)
  );

  return (
    <aside className="z-30 flex h-full w-[360px] shrink-0 flex-col overflow-hidden border-l border-forge-border bg-forge-surface xl:w-[380px] max-sm:absolute max-sm:right-0 max-sm:w-[min(26rem,calc(100vw-4rem))] max-sm:shadow-float">
      {/* Header */}
      <div className="flex h-12 shrink-0 items-center justify-between border-b border-forge-border bg-forge-panel/70 px-4">
        <div className="flex items-center gap-2 min-w-0">
          <span className="text-xs font-semibold text-forge-text font-sans">Task Inspector</span>
          {formDirty && (
            <span className="px-1.5 py-0.5 rounded bg-amber-500/15 border border-amber-500/40 text-[10px] font-mono text-amber-300">
              Edited
            </span>
          )}
        </div>
        <button
          type="button"
          onClick={onClose}
          aria-label="Close task inspector"
          className="rounded-md p-1.5 text-forge-textMuted transition-colors hover:bg-forge-surfaceHover hover:text-forge-text"
        >
          <X className="w-4 h-4" />
        </button>
      </div>

      {/* Body */}
      <div className="flex-1 space-y-5 overflow-y-auto p-4 text-xs">
        <section aria-labelledby="inspector-overview" className="space-y-2.5">
        <h3 id="inspector-overview" className="ff-eyebrow">Overview</h3>
        <div className="flex items-center justify-between rounded-xl border border-forge-border bg-forge-bg p-3">
          <div>
            <div className="text-[10px] font-mono uppercase text-forge-textDim mb-1">Status</div>
            <StatusBadge status={task.status} size="sm" />
          </div>
          <div className="text-right font-mono text-[10px] text-forge-textDim">
            <div>Last duration</div>
            <div className="text-forge-text">{formatDuration(task.executionTimeMs)}</div>
          </div>
        </div>
        </section>

        {unsupportedKeys.length > 0 && (
          <div className="p-2.5 rounded bg-amber-500/10 border border-amber-500/30 text-amber-200 text-[11px] space-y-1.5">
            <div className="flex items-center gap-1.5 font-semibold text-amber-300">
              <AlertTriangle className="w-3.5 h-3.5 shrink-0" />
              <span>Legacy unsupported fields present</span>
            </div>
            <div className="font-mono text-[10px] text-amber-200/80">
              Unsupported: {unsupportedKeys.join(', ')}. Applying changes cleans unsupported keys so the workflow can be saved.
            </div>
          </div>
        )}

        {task.errorMessage && (
          <section aria-label="Validation and execution errors" className="space-y-2">
          <h3 className="ff-eyebrow text-forge-danger">Validation &amp; errors</h3>
          <div className="p-2.5 rounded bg-rose-500/10 border border-rose-500/30 text-rose-300 font-mono text-[11px] leading-relaxed select-text">
            <span className="font-semibold block mb-0.5 text-rose-400">
              {task.status === 'SKIPPED' ? 'Skipped Reason:' : 'Execution Error:'}
            </span>
            {task.errorMessage}
          </div>
          </section>
        )}

        {/* Identity & Metadata */}
        <section aria-labelledby="inspector-task-overview" className="space-y-3">
          <div className="flex items-center justify-between"><h3 id="inspector-task-overview" className="ff-eyebrow">Task details</h3><span className="rounded-md border border-forge-border bg-forge-bg px-2 py-1 font-mono text-[10px] uppercase text-forge-textDim">{type}</span></div>
          <div className="grid grid-cols-2 gap-2">
            <div>
              <label className="block text-[10px] font-mono uppercase tracking-wider text-forge-textDim mb-1">
                Task ID
              </label>
              <input
                type="text"
                value={taskIdInput}
                onChange={(e) => {
                  setTaskIdInput(e.target.value);
                  markDirty();
                }}
                className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text focus:border-forge-accent outline-none font-mono"
              />
            </div>
            <div>
              <label className="block text-[10px] font-mono uppercase tracking-wider text-forge-textDim mb-1">
                Task Type
              </label>
              {(['extract', 'xlsx', 'validate', 'transform', 'load', 'http'] as TaskType[]).includes(type) ? (
                <select
                  value={type}
                  onChange={(e) => handleTypeChange(e.target.value as TaskType)}
                  className="w-full px-2 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text focus:border-forge-accent outline-none font-mono"
                >
                  <option value="extract">extract (CSV)</option>
                  <option value="xlsx">xlsx (Excel)</option>
                  <option value="validate">validate</option>
                  <option value="transform">transform</option>
                  <option value="load">load (CSV out)</option>
                  <option value="http">http (request)</option>
                </select>
              ) : (
                <div className="rounded border border-amber-500/30 bg-amber-500/10 px-2 py-1.5 text-[11px] text-amber-200 font-mono">
                  unsupported: {type}
                </div>
              )}
            </div>
          </div>

          <div>
            <label className="block text-[10px] font-mono uppercase tracking-wider text-forge-textDim mb-1">
              Task Name
            </label>
            <input
              type="text"
              value={name}
              onChange={(e) => {
                setName(e.target.value);
                markDirty();
              }}
              className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text focus:border-forge-accent outline-none font-sans"
            />
          </div>

          <div>
            <label className="block text-[10px] font-mono uppercase tracking-wider text-forge-textDim mb-1">
              Description
            </label>
            <textarea
              rows={2}
              value={description}
              onChange={(e) => {
                setDescription(e.target.value);
                markDirty();
              }}
              className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text focus:border-forge-accent outline-none font-sans resize-none"
            />
          </div>
        </section>

        {/* Dependencies */}
        <section aria-labelledby="inspector-dependencies" className="space-y-2.5 border-t border-forge-borderSubtle pt-4">
          <h3 id="inspector-dependencies" className="ff-eyebrow">Dependencies</h3>
          <div className="text-[10px] font-mono uppercase tracking-wider text-forge-textDim flex items-center justify-between">
            <span className="flex items-center gap-1">
              <ArrowLeft className="w-3 h-3" />
              <span>Prerequisites ({incomingDependencies.length})</span>
            </span>
            <span className="text-forge-textDim">Runs before</span>
          </div>

          {incomingDependencies.length === 0 ? (
            <div className="text-[11px] font-mono text-forge-textDim italic px-2 py-1 bg-forge-bg/50 rounded border border-forge-borderSubtle">
              Root task (no prerequisites)
            </div>
          ) : (
            <div className="space-y-1">
              {incomingDependencies.map((prereqId) => {
                const prereq = allTasks.find((t) => t.id === prereqId);
                return (
                  <div
                    key={prereqId}
                    className="flex items-center justify-between px-2.5 py-1 rounded bg-forge-bg border border-forge-border"
                  >
                    <button
                      type="button"
                      onClick={() => onSelectTaskById(prereqId)}
                      className="font-mono text-[11px] text-forge-text hover:text-forge-accent flex items-center gap-1 truncate text-left"
                    >
                      <ExternalLink className="w-3 h-3 text-forge-textDim shrink-0" />
                      <span className="truncate">{prereq?.name || prereqId}</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => onRemoveDependency(prereqId, task.id)}
                      title="Remove dependency"
                      className="p-0.5 text-forge-textDim hover:text-rose-400 transition-colors"
                    >
                      <X className="w-3 h-3" />
                    </button>
                  </div>
                );
              })}
            </div>
          )}

          {availablePrereqs.length > 0 && (
            <div className="flex gap-1.5">
              <select
                value={selectedPrereqToAdd}
                onChange={(e) => setSelectedPrereqToAdd(e.target.value)}
                className="flex-1 px-2 py-1 rounded bg-forge-bg border border-forge-border text-[11px] text-forge-text focus:border-forge-accent outline-none font-mono"
              >
                <option value="">Add prerequisite...</option>
                {availablePrereqs.map((t) => (
                  <option key={t.id} value={t.id}>
                    {t.name} ({t.id})
                  </option>
                ))}
              </select>
              <button
                type="button"
                disabled={!selectedPrereqToAdd}
                onClick={() => {
                  if (selectedPrereqToAdd) {
                    onAddDependency(selectedPrereqToAdd, task.id);
                    setSelectedPrereqToAdd('');
                  }
                }}
                className="px-2 py-1 rounded bg-forge-panel hover:bg-forge-surfaceHover border border-forge-border text-forge-text text-[11px] disabled:opacity-40 flex items-center gap-1"
              >
                <Plus className="w-3 h-3" />
                <span>Add</span>
              </button>
            </div>
          )}

          <div className="text-[10px] font-mono uppercase tracking-wider text-forge-textDim flex items-center justify-between pt-1">
            <span className="flex items-center gap-1">
              <ArrowRight className="w-3 h-3" />
              <span>Dependents ({outgoingDependencies.length})</span>
            </span>
            <span className="text-forge-textDim">Runs after</span>
          </div>
          {outgoingDependencies.length === 0 ? (
            <div className="text-[11px] font-mono text-forge-textDim italic px-2 py-1 bg-forge-bg/50 rounded border border-forge-borderSubtle">
              Terminal task (no dependents)
            </div>
          ) : (
            <div className="space-y-1">
              {outgoingDependencies.map((depId) => {
                const dep = allTasks.find((t) => t.id === depId);
                return (
                  <div
                    key={depId}
                    className="flex items-center justify-between px-2.5 py-1 rounded bg-forge-bg border border-forge-border"
                  >
                    <button
                      type="button"
                      onClick={() => onSelectTaskById(depId)}
                      className="font-mono text-[11px] text-forge-text hover:text-forge-accent flex items-center gap-1 truncate text-left"
                    >
                      <ExternalLink className="w-3 h-3 text-forge-textDim shrink-0" />
                      <span className="truncate">{dep?.name || depId}</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => onRemoveDependency(task.id, depId)}
                      title="Remove dependency"
                      className="p-0.5 text-forge-textDim hover:text-rose-400 transition-colors"
                    >
                      <X className="w-3 h-3" />
                    </button>
                  </div>
                );
              })}
            </div>
          )}
        </section>

        {/* Task Configuration */}
        <section aria-labelledby="inspector-configuration" className="space-y-3 border-t border-forge-borderSubtle pt-4">
          <h3 id="inspector-configuration" className="ff-eyebrow">Configuration</h3>
          <div className="flex items-center justify-between">
            <span className="text-[10px] font-mono uppercase tracking-wider text-forge-textDim">
              Task configuration
            </span>
            {(type === 'validate' || type === 'transform' || type === 'http') && (
              <div className="flex items-center rounded border border-forge-border bg-forge-bg p-0.5 text-[10px] font-mono">
                <button
                  type="button"
                  onClick={() => handleSwitchMode('form')}
                  className={`flex items-center gap-1 px-2 py-0.5 rounded ${
                    editorMode === 'form' ? 'bg-forge-surfaceHover text-forge-text' : 'text-forge-textDim'
                  }`}
                >
                  <Sliders className="w-3 h-3" />
                  <span>Form</span>
                </button>
                <button
                  type="button"
                  onClick={() => handleSwitchMode('json')}
                  className={`flex items-center gap-1 px-2 py-0.5 rounded ${
                    editorMode === 'json' ? 'bg-forge-surfaceHover text-forge-text' : 'text-forge-textDim'
                  }`}
                >
                  <Code className="w-3 h-3" />
                  <span>JSON</span>
                </button>
              </div>
            )}
          </div>

          {configError && (
            <div role="alert" className="space-y-1.5 rounded border border-rose-500/30 bg-rose-500/10 p-2 text-[11px] font-mono text-rose-300">
              <span className="ff-eyebrow block text-forge-danger">Validation &amp; errors</span>
              {configError}
            </div>
          )}

          {type === 'extract' || type === 'load' ? (
            <div>
              <label className="block text-[10px] font-mono text-forge-textMuted mb-1">
                {type === 'load' ? 'Output Destination' : 'Input Source'}
              </label>
              <input
                type="text"
                value={endpointValue}
                onChange={(e) => {
                  setEndpointValue(e.target.value);
                  markDirty();
                }}
                placeholder={type === 'load' ? 'local://outputs' : 'local://upload'}
                className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text font-mono focus:border-forge-accent outline-none"
              />
            </div>
          ) : type === 'xlsx' ? (
            <div className="space-y-2.5">
              <div>
                <label className="block text-[10px] font-mono text-forge-textMuted mb-1">
                  Worksheet Name (optional; overrides index)
                </label>
                <input
                  type="text"
                  value={sheetName}
                  onChange={(e) => {
                    setSheetName(e.target.value);
                    markDirty();
                  }}
                  placeholder="Leave blank to use sheetIndex"
                  className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text font-mono focus:border-forge-accent outline-none"
                />
              </div>
              <div className="grid grid-cols-2 gap-2">
                <div>
                  <label className="block text-[10px] font-mono text-forge-textMuted mb-1">
                    Sheet Index (1-based)
                  </label>
                  <input
                    type="number"
                    min={1}
                    value={sheetIndex}
                    onChange={(e) => {
                      setSheetIndex(e.target.value);
                      markDirty();
                    }}
                    className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text font-mono focus:border-forge-accent outline-none"
                  />
                </div>
                <div>
                  <label className="block text-[10px] font-mono text-forge-textMuted mb-1">
                    Header Row (1-based)
                  </label>
                  <input
                    type="number"
                    min={1}
                    value={headerRow}
                    onChange={(e) => {
                      setHeaderRow(e.target.value);
                      markDirty();
                    }}
                    className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text font-mono focus:border-forge-accent outline-none"
                  />
                </div>
              </div>
            </div>
          ) : type === 'validate' ? (
            <div className="space-y-2.5">
              <div>
                <label className="block text-[10px] font-mono text-forge-textMuted mb-1">
                  Invalid Row Policy
                </label>
                <select
                  value={onInvalidRow}
                  onChange={(e) => {
                    setOnInvalidRow(e.target.value as 'reject' | 'fail');
                    markDirty();
                  }}
                  className="w-full px-2 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text font-mono focus:border-forge-accent outline-none"
                >
                  <option value="reject">reject (filter invalid rows & report)</option>
                  <option value="fail">fail (halt task on first invalid row)</option>
                </select>
              </div>
              {editorMode === 'json' ? (
                <textarea
                  rows={7}
                  value={rulesJson}
                  onChange={(e) => {
                    setRulesJson(e.target.value);
                    markDirty();
                  }}
                  className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-[11px] text-forge-text font-mono focus:border-forge-accent outline-none"
                />
              ) : (
                <div className="space-y-2">
                  {rules.length === 0 && (
                    <div className="text-[11px] text-forge-textDim italic px-2 py-1.5 bg-forge-bg/60 rounded border border-forge-borderSubtle">
                      No validation rules configured. All rows pass through.
                    </div>
                  )}
                  {rules.map((rule, idx) => (
                    <div key={idx} className="p-2 rounded bg-forge-bg border border-forge-border space-y-1.5">
                      <div className="flex items-center justify-between gap-1">
                        <select
                          value={rule.operation}
                          onChange={(e) => updateRule(idx, { operation: e.target.value })}
                          className="flex-1 px-1.5 py-1 rounded bg-forge-surface border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                        >
                          {VALIDATE_OPS.map((op) => (
                            <option key={op} value={op}>
                              {op}
                            </option>
                          ))}
                        </select>
                        <button
                          type="button"
                          onClick={() => removeRule(idx)}
                          className="p-1 text-forge-textDim hover:text-rose-400"
                          title="Remove rule"
                        >
                          <Trash2 className="w-3 h-3" />
                        </button>
                      </div>
                      <input
                        type="text"
                        placeholder="Column name (e.g. email)"
                        value={rule.column || ''}
                        onChange={(e) => updateRule(idx, { column: e.target.value })}
                        className="w-full px-2 py-1 rounded bg-forge-surface border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                      />
                      {['min', 'max', 'minLength', 'maxLength', 'matches'].includes(rule.operation) && (
                        <input
                          type="text"
                          placeholder={rule.operation === 'matches' ? 'Regex pattern' : 'Threshold value'}
                          value={rule.value ?? ''}
                          onChange={(e) =>
                            updateRule(idx, {
                              value:
                                rule.operation === 'matches'
                                  ? e.target.value
                                  : e.target.value === '' || Number.isNaN(Number(e.target.value))
                                  ? e.target.value
                                  : Number(e.target.value),
                            })
                          }
                          className="w-full px-2 py-1 rounded bg-forge-surface border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                        />
                      )}
                      {rule.operation === 'oneOf' && (
                        <input
                          type="text"
                          placeholder="Allowed values (comma-separated)"
                          value={(rule.values || []).join(',')}
                          onChange={(e) =>
                            updateRule(idx, {
                              values: e.target.value
                                .split(',')
                                .map((s) => s.trim())
                                .filter((s) => s.length > 0),
                            })
                          }
                          className="w-full px-2 py-1 rounded bg-forge-surface border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                        />
                      )}
                    </div>
                  ))}
                  <button
                    type="button"
                    onClick={addRule}
                    className="w-full py-1.5 rounded border border-dashed border-forge-border hover:border-forge-accent text-[11px] font-mono text-forge-textMuted hover:text-forge-text flex items-center justify-center gap-1"
                  >
                    <Plus className="w-3 h-3" />
                    <span>Add Validation Rule</span>
                  </button>
                </div>
              )}
            </div>
          ) : type === 'transform' ? (
            editorMode === 'json' ? (
              <div className="space-y-1.5">
                <textarea
                  rows={7}
                  value={rulesJson}
                  onChange={(e) => {
                    setRulesJson(e.target.value);
                    markDirty();
                  }}
                  className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-[11px] text-forge-text font-mono focus:border-forge-accent outline-none"
                />
                <div className="text-[10px] text-forge-textDim">
                  Supports: trim, uppercase, lowercase, copy, rename, select, reorder, default, cast, filter, derive.
                </div>
              </div>
            ) : (
              <div className="space-y-2">
                {rules.length === 0 && (
                  <div className="text-[11px] text-forge-textDim italic px-2 py-1.5 bg-forge-bg/60 rounded border border-forge-borderSubtle">
                    No transform rules configured. Records pass unchanged.
                  </div>
                )}
                {rules.map((rule, idx) => (
                  <div key={idx} className="p-2 rounded bg-forge-bg border border-forge-border space-y-1.5">
                    <div className="flex items-center justify-between gap-1">
                      <select
                        value={rule.operation}
                        onChange={(e) => updateRule(idx, { operation: e.target.value })}
                        className="flex-1 px-1.5 py-1 rounded bg-forge-surface border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                      >
                        {TRANSFORM_OPS.map((op) => (
                          <option key={op} value={op}>
                            {op}
                          </option>
                        ))}
                      </select>
                      <button
                        type="button"
                        onClick={() => removeRule(idx)}
                        className="p-1 text-forge-textDim hover:text-rose-400"
                        title="Remove rule"
                      >
                        <Trash2 className="w-3 h-3" />
                      </button>
                    </div>

                    {!['select', 'reorder', 'derive'].includes(rule.operation) && (
                      <input
                        type="text"
                        placeholder="Source column"
                        value={rule.column || ''}
                        onChange={(e) => updateRule(idx, { column: e.target.value })}
                        className="w-full px-2 py-1 rounded bg-forge-surface border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                      />
                    )}
                    {['trim', 'uppercase', 'lowercase', 'copy', 'rename', 'default', 'cast', 'derive'].includes(
                      rule.operation
                    ) && (
                      <input
                        type="text"
                        placeholder={
                          ['rename', 'derive'].includes(rule.operation)
                            ? 'Target column (required)'
                            : 'Target column (optional)'
                        }
                        value={rule.target || ''}
                        onChange={(e) => updateRule(idx, { target: e.target.value })}
                        className="w-full px-2 py-1 rounded bg-forge-surface border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                      />
                    )}
                    {['select', 'reorder'].includes(rule.operation) && (
                      <input
                        type="text"
                        placeholder="Columns in order (comma-separated)"
                        value={(rule.columns || []).join(',')}
                        onChange={(e) =>
                          updateRule(idx, {
                            columns: e.target.value
                              .split(',')
                              .map((s) => s.trim())
                              .filter((s) => s.length > 0),
                          })
                        }
                        className="w-full px-2 py-1 rounded bg-forge-surface border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                      />
                    )}
                    {rule.operation === 'default' && (
                      <input
                        type="text"
                        placeholder="Fallback value if empty"
                        value={rule.value ?? ''}
                        onChange={(e) => updateRule(idx, { value: e.target.value })}
                        className="w-full px-2 py-1 rounded bg-forge-surface border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                      />
                    )}
                    {rule.operation === 'cast' && (
                      <select
                        value={rule.dataType || 'string'}
                        onChange={(e) =>
                          updateRule(idx, {
                            dataType: e.target.value as 'integer' | 'decimal' | 'boolean' | 'string',
                          })
                        }
                        className="w-full px-2 py-1 rounded bg-forge-surface border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                      >
                        <option value="integer">integer</option>
                        <option value="decimal">decimal</option>
                        <option value="boolean">boolean</option>
                        <option value="string">string</option>
                      </select>
                    )}
                    {rule.operation === 'filter' && (
                      <div className="grid grid-cols-2 gap-1.5">
                        <select
                          value={rule.operator || 'equals'}
                          onChange={(e) => updateRule(idx, { operator: e.target.value })}
                          className="px-2 py-1 rounded bg-forge-surface border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                        >
                          <option value="equals">equals</option>
                          <option value="notEquals">notEquals</option>
                          <option value="contains">contains</option>
                          <option value="notEmpty">notEmpty</option>
                          <option value="isEmpty">isEmpty</option>
                          <option value="gt">gt (&gt;)</option>
                          <option value="gte">gte (&gt;=)</option>
                          <option value="lt">lt (&lt;)</option>
                          <option value="lte">lte (&lt;=)</option>
                        </select>
                        {!['notEmpty', 'isEmpty'].includes(rule.operator || 'equals') && (
                          <input
                            type="text"
                            placeholder="Value"
                            value={rule.value ?? ''}
                            onChange={(e) => updateRule(idx, { value: e.target.value })}
                            className="px-2 py-1 rounded bg-forge-surface border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                          />
                        )}
                      </div>
                    )}
                    {rule.operation === 'derive' && (
                      <input
                        type="text"
                        placeholder="e.g. concat(first, ' ', last) or add(a, b)"
                        value={rule.expression || ''}
                        onChange={(e) => updateRule(idx, { expression: e.target.value })}
                        className="w-full px-2 py-1 rounded bg-forge-surface border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                      />
                    )}
                  </div>
                ))}
                <button
                  type="button"
                  onClick={addRule}
                  className="w-full py-1.5 rounded border border-dashed border-forge-border hover:border-forge-accent text-[11px] font-mono text-forge-textMuted hover:text-forge-text flex items-center justify-center gap-1"
                >
                  <Plus className="w-3 h-3" />
                  <span>Add Transform Rule</span>
                </button>
              </div>
            )
          ) : type === 'http' ? (
            editorMode === 'json' ? (
              <textarea
                rows={10}
                value={httpConfigJson}
                onChange={(e) => {
                  setHttpConfigJson(e.target.value);
                  markDirty();
                }}
                className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-[11px] text-forge-text font-mono focus:border-forge-accent outline-none"
              />
            ) : (
              <div className="space-y-2.5">
                <div className="space-y-2">
                  <div className="ff-eyebrow">Request</div>
                  <div className="grid grid-cols-3 gap-2">
                  <div>
                    <label className="block text-[10px] font-mono text-forge-textMuted mb-1">Method</label>
                    <select
                      value={httpMethod}
                      onChange={(e) => {
                        setHttpMethod(e.target.value);
                        markDirty();
                      }}
                      className="w-full px-2 py-1.5 rounded bg-forge-bg border border-forge-border text-xs font-mono text-forge-text outline-none"
                    >
                      {['GET', 'POST', 'PUT', 'PATCH', 'DELETE', 'HEAD'].map((m) => (
                        <option key={m} value={m}>
                          {m}
                        </option>
                      ))}
                    </select>
                  </div>
                  <div className="col-span-2">
                    <label className="block text-[10px] font-mono text-forge-textMuted mb-1">URL</label>
                    <input
                      type="text"
                      value={httpUrl}
                      onChange={(e) => {
                        setHttpUrl(e.target.value);
                        markDirty();
                      }}
                      placeholder="https://api.example.com/resource"
                      className="w-full px-2 py-1.5 rounded bg-forge-bg border border-forge-border text-xs font-mono text-forge-text outline-none"
                    />
                  </div>
                  </div>
                </div>
                <div className="space-y-2">
                  <div className="ff-eyebrow">Execution settings</div>
                <div className="grid grid-cols-3 gap-2">
                  <div>
                    <label className="block text-[10px] font-mono text-forge-textMuted mb-1">Timeout ms</label>
                    <input
                      type="number"
                      min={100}
                      max={120000}
                      value={httpTimeoutMs}
                      onChange={(e) => {
                        setHttpTimeoutMs(e.target.value);
                        markDirty();
                      }}
                      className="w-full px-2 py-1 rounded bg-forge-bg border border-forge-border text-xs font-mono text-forge-text outline-none"
                    />
                  </div>
                  <div>
                    <label className="block text-[10px] font-mono text-forge-textMuted mb-1">Retries (0-5)</label>
                    <input
                      type="number"
                      min={0}
                      max={5}
                      value={httpRetries}
                      onChange={(e) => {
                        setHttpRetries(e.target.value);
                        markDirty();
                      }}
                      className="w-full px-2 py-1 rounded bg-forge-bg border border-forge-border text-xs font-mono text-forge-text outline-none"
                    />
                  </div>
                  <div>
                    <label className="block text-[10px] font-mono text-forge-textMuted mb-1">Delay ms</label>
                    <input
                      type="number"
                      min={0}
                      max={30000}
                      value={httpRetryDelayMs}
                      onChange={(e) => {
                        setHttpRetryDelayMs(e.target.value);
                        markDirty();
                      }}
                      className="w-full px-2 py-1 rounded bg-forge-bg border border-forge-border text-xs font-mono text-forge-text outline-none"
                    />
                  </div>
                </div>
                </div>
                <div>
                  <label className="block text-[10px] font-mono text-forge-textMuted mb-1">Headers (JSON)</label>
                  <textarea
                    rows={2}
                    value={httpHeadersJson}
                    onChange={(e) => {
                      setHttpHeadersJson(e.target.value);
                      markDirty();
                    }}
                    className="w-full px-2 py-1 rounded bg-forge-bg border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                  />
                </div>
                <div>
                  <label className="block text-[10px] font-mono text-forge-textMuted mb-1">Query Params (JSON)</label>
                  <textarea
                    rows={2}
                    value={httpQueryParamsJson}
                    onChange={(e) => {
                      setHttpQueryParamsJson(e.target.value);
                      markDirty();
                    }}
                    className="w-full px-2 py-1 rounded bg-forge-bg border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                  />
                </div>
                {!['GET', 'HEAD'].includes(httpMethod) && (
                  <div>
                    <label className="block text-[10px] font-mono text-forge-textMuted mb-1">Request Body</label>
                    <textarea
                      rows={3}
                      value={httpBody}
                      onChange={(e) => {
                        setHttpBody(e.target.value);
                        markDirty();
                      }}
                      className="w-full px-2 py-1 rounded bg-forge-bg border border-forge-border text-[11px] font-mono text-forge-text outline-none"
                    />
                  </div>
                )}
              </div>
            )
          ) : (
            <div className="p-2.5 rounded bg-rose-500/10 border border-rose-500/30 text-[11px] text-rose-300">
              Change task type to a supported handler or delete this task.
            </div>
          )}
        </section>
      </div>

      {/* Footer */}
      <div className="flex shrink-0 items-center justify-between border-t border-forge-border bg-forge-panel p-3">
        <button
          type="button"
          onClick={() => onDeleteTask(task.id)}
          className="flex items-center gap-1 px-2.5 py-1.5 rounded text-rose-400 hover:text-rose-300 hover:bg-rose-500/10 border border-transparent hover:border-rose-500/20 text-xs transition-colors"
        >
          <Trash2 className="w-3.5 h-3.5" />
          <span>Delete</span>
        </button>

        <button
          type="button"
          onClick={handleSave}
          className="flex items-center gap-1.5 px-3 py-1.5 rounded bg-forge-accent hover:bg-forge-accentHover text-white text-xs font-medium transition-colors"
        >
          {isSaved ? <Check className="w-3.5 h-3.5" /> : null}
          <span>{isSaved ? 'Applied' : 'Apply Changes'}</span>
        </button>
      </div>
    </aside>
  );
};

function cleanRule(r: TaskRule): TaskRule {
  const out: TaskRule = { operation: r.operation };
  if (r.column !== undefined && r.column !== '') out.column = r.column.trim();
  if (r.target !== undefined && r.target !== '') out.target = r.target.trim();
  if (r.columns !== undefined) out.columns = r.columns;
  if (r.value !== undefined && r.value !== '') out.value = r.value;
  if (r.values !== undefined) out.values = r.values;
  if (r.dataType !== undefined) out.dataType = r.dataType;
  if (r.operator !== undefined) out.operator = r.operator;
  if (r.expression !== undefined && r.expression !== '') out.expression = r.expression.trim();
  return out;
}
