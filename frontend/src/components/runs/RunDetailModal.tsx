import React, { useEffect, useState } from 'react';
import { 
  X, 
  ExternalLink, 
  AlertTriangle, 
  Terminal, 
  Layers, 
  ArrowRight 
} from 'lucide-react';
import { WorkflowRun } from '../../types/run';
import { StatusBadge } from '../common/StatusBadge';
import { formatDuration, formatDate, cn } from '../../utils/formatters';
import { api } from '../../api';

interface RunDetailModalProps {
  run: WorkflowRun;
  isOpen: boolean;
  onClose: () => void;
  onNavigateToTaskInGraph: (workflowId: string, taskId: string) => void;
}

export const RunDetailModal: React.FC<RunDetailModalProps> = ({
  run,
  isOpen,
  onClose,
  onNavigateToTaskInGraph,
}) => {
  const [activeTab, setActiveTab] = useState<'tasks' | 'logs' | 'output'>('tasks');
  const [logFilter, setLogFilter] = useState<string>('ALL');
  const [preview, setPreview] = useState<Awaited<ReturnType<typeof api.outputPreview>> | null>(null);
  const [previewLoading, setPreviewLoading] = useState(false);
  const [previewError, setPreviewError] = useState<string | null>(null);
  const [expandedTask, setExpandedTask] = useState<string | null>(null);
  const [selectedOutputIndex, setSelectedOutputIndex] = useState(0);
  const [downloadState, setDownloadState] = useState<'idle' | 'loading' | 'success' | 'error'>('idle');
  const [downloadError, setDownloadError] = useState<string | null>(null);

  useEffect(() => { setSelectedOutputIndex(0); }, [run.id]);

  const handleDownload = async () => {
    setDownloadState('loading'); setDownloadError(null);
    try { await api.downloadOutput(run.id, selectedOutputIndex); setDownloadState('success'); }
    catch (error) { setDownloadError((error as Error).message); setDownloadState('error'); }
  };

  useEffect(() => {
    if (activeTab !== 'output' || !run.outputFiles?.length) return;
    setPreviewLoading(true); setPreviewError(null);
    api.outputPreview(run.id, selectedOutputIndex).then(setPreview).catch((error: Error) => { setPreview(null); setPreviewError(error.message); }).finally(() => setPreviewLoading(false));
  }, [activeTab, run.id, run.outputFiles, selectedOutputIndex]);

  if (!isOpen) return null;

  const filteredLogs = run.logs.filter((l) => {
    if (logFilter === 'ALL') return true;
    return l.level === logFilter;
  });
  const sequence = run.executionOrder?.length
    ? [...run.executionOrder.map((id) => run.taskRecords.find((task) => task.taskId === id)).filter((task): task is (typeof run.taskRecords)[number] => Boolean(task)), ...run.taskRecords.filter((task) => !run.executionOrder?.includes(task.taskId))]
    : run.taskRecords;

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/65 backdrop-blur-sm p-4 select-none">
      <div className="w-full max-w-4xl h-[85vh] bg-forge-surface border border-forge-border rounded-lg shadow-2xl flex flex-col overflow-hidden animate-in fade-in zoom-in-95 duration-100">
        {/* Header */}
        <div className="px-5 py-3.5 border-b border-forge-border bg-forge-panel flex items-center justify-between shrink-0">
          <div className="flex items-center gap-3">
            <span className="font-mono text-xs font-semibold text-forge-text">
              {run.id}
            </span>
            <span className="text-forge-textDim font-mono">•</span>
            <span className="text-xs text-forge-text font-medium">
              {run.workflowName}
            </span>
            <span className="font-mono text-[10px] text-forge-textDim px-1.5 py-0.2 rounded bg-forge-bg border border-forge-border">
              {run.workflowVersion}
            </span>
            <StatusBadge status={run.status} size="sm" />
          </div>

          <div className="flex items-center gap-2">
            <button
              onClick={() => onNavigateToTaskInGraph(run.workflowId, run.failedTaskId || run.taskRecords[0]?.taskId || '')}
              disabled={!run.failedTaskId && !run.taskRecords.length}
              className="flex items-center gap-1.5 px-2.5 py-1 rounded bg-forge-bg hover:bg-forge-surfaceHover border border-forge-border text-xs text-forge-textMuted hover:text-forge-text transition-colors"
              title="Open Workflow Canvas"
            >
              <ExternalLink className="w-3.5 h-3.5 text-forge-accent" />
              <span>Open in Graph</span>
            </button>
            <button
              onClick={onClose}
              className="p-1 rounded text-forge-textMuted hover:text-forge-text transition-colors"
            >
              <X className="w-4 h-4" />
            </button>
          </div>
        </div>

        {/* Overview Stats Bar */}
        <div className="grid grid-cols-4 px-5 py-3 border-b border-forge-border bg-forge-bg text-[11px] font-mono shrink-0">
          <div>
            <div className="text-forge-textDim text-[10px] uppercase">Started At</div>
            <div className="text-forge-text mt-0.5">{formatDate(run.startTime)}</div>
          </div>
          <div>
            <div className="text-forge-textDim text-[10px] uppercase">Duration</div>
            <div className="text-forge-text mt-0.5">{formatDuration(run.durationMs)}</div>
          </div>
          <div>
            <div className="text-forge-textDim text-[10px] uppercase">Trigger</div>
            <div className="text-forge-text mt-0.5 truncate">{run.triggeredBy}</div>
          </div>
          <div>
            <div className="text-forge-textDim text-[10px] uppercase">Tasks Executed</div>
            <div className="text-forge-text mt-0.5">
              {run.taskRecords.filter((t) => t.status === 'SUCCESS' || t.status === 'FAILED').length} / {run.taskRecords.length} executed
            </div>
          </div>
        </div>

        {(run.inputRows !== undefined || run.outputRows !== undefined || run.rejectedRowCount !== undefined) && (
          <div className="px-5 py-3 border-b border-forge-border bg-forge-surface grid grid-cols-2 md:grid-cols-4 gap-3 text-xs">
            <div><div className="text-[10px] uppercase text-forge-textDim">Input</div><div className="mt-1 text-forge-text truncate" title={run.inputFileName}>{run.inputFileName} · {run.inputRows} rows</div></div>
            <div><div className="text-[10px] uppercase text-forge-textDim">Output rows</div><div className="mt-1 text-emerald-300">{run.outputRows ?? 'N/A'}</div></div>
            {run.validRows !== undefined && <div><div className="text-[10px] uppercase text-forge-textDim">Valid rows</div><div className="mt-1 text-emerald-300">{run.validRows}</div></div>}
            {run.rejectedRowCount !== undefined && <div><div className="text-[10px] uppercase text-forge-textDim">Rejected rows</div><div className="mt-1 text-amber-300">{run.rejectedRowCount}</div></div>}
            {run.outputFiles?.map((file,index) => <div key={file} className="col-span-2 md:col-span-4"><div className="text-[10px] uppercase text-forge-textDim">Output CSV {index + 1}</div><button onClick={() => { setSelectedOutputIndex(index); setDownloadState('idle'); setActiveTab('output'); }} className="mt-1 text-left font-mono text-[11px] text-sky-300 hover:text-sky-200 underline break-all select-text" title="Open generated CSV preview">{file} · Preview</button></div>)}
            {!!run.rejectedRows?.length && <div className="col-span-2 md:col-span-4"><div className="text-[10px] uppercase text-forge-textDim mb-1">Rejected rows</div><div className="space-y-1">{run.rejectedRows.map((row) => <div key={row.rowNumber} className="text-[11px] text-amber-200">Row {row.rowNumber}: {row.reason}{row.values && <div className="mt-0.5 text-forge-textDim break-all">{Object.entries(row.values).map(([column, value]) => `${column}=${value}`).join(' · ')}</div>}</div>)}</div></div>}
          </div>
        )}

        {/* Failure Callout Banner */}
        {run.status === 'FAILED' && run.failedTaskId && (
          <div className="px-5 py-3 bg-rose-950/40 border-b border-rose-500/30 flex items-start justify-between gap-4 shrink-0">
            <div className="flex items-start gap-2.5">
              <AlertTriangle className="w-4 h-4 text-rose-400 shrink-0 mt-0.5" />
              <div>
                <div className="text-xs font-semibold text-rose-300 font-sans">
                  Execution failed at task <span className="font-mono text-rose-200">[{run.failedTaskId}]</span>
                </div>
                <div className="text-[11px] font-mono text-rose-300/90 mt-0.5">
                  {run.failureReason || 'Uncaught runtime exception occurred.'}
                </div>
              </div>
            </div>

            <button
              onClick={() => onNavigateToTaskInGraph(run.workflowId, run.failedTaskId!)}
              className="flex items-center gap-1 px-2.5 py-1 rounded bg-rose-500/20 hover:bg-rose-500/30 text-rose-200 border border-rose-500/40 text-xs font-mono shrink-0 transition-colors"
            >
              <span>Locate in DAG</span>
              <ArrowRight className="w-3.5 h-3.5" />
            </button>
          </div>
        )}

        {/* Tab Switcher */}
        <div className="px-5 border-b border-forge-border bg-forge-surface flex items-center justify-between shrink-0">
          <div className="flex gap-4">
            <button
              onClick={() => setActiveTab('tasks')}
              className={cn(
                'py-2.5 text-xs font-medium border-b-2 transition-colors flex items-center gap-1.5',
                activeTab === 'tasks'
                  ? 'border-forge-accent text-forge-text'
                  : 'border-transparent text-forge-textDim hover:text-forge-text'
              )}
            >
              <Layers className="w-3.5 h-3.5" />
              <span>Task Breakdown ({run.taskRecords.length})</span>
            </button>
            <button
              onClick={() => setActiveTab('logs')}
              className={cn(
                'py-2.5 text-xs font-medium border-b-2 transition-colors flex items-center gap-1.5',
                activeTab === 'logs'
                  ? 'border-forge-accent text-forge-text'
                  : 'border-transparent text-forge-textDim hover:text-forge-text'
              )}
            >
              <Terminal className="w-3.5 h-3.5" />
              <span>Execution Logs ({run.logs.length})</span>
            </button>
            <button onClick={() => setActiveTab('output')} disabled={!run.outputFiles?.length} className={cn('py-2.5 text-xs font-medium border-b-2 transition-colors disabled:opacity-40 disabled:cursor-not-allowed', activeTab === 'output' ? 'border-forge-accent text-forge-text' : 'border-transparent text-forge-textDim hover:text-forge-text')}>Output CSV</button>
          </div>

          {activeTab === 'logs' && (
            <div className="flex items-center gap-1 font-mono text-[10px]">
              {['ALL', 'INFO', 'WARN', 'ERROR'].map((lvl) => (
                <button
                  key={lvl}
                  onClick={() => setLogFilter(lvl)}
                  className={cn(
                    'px-2 py-0.5 rounded border transition-colors',
                    logFilter === lvl
                      ? 'bg-forge-surfaceHover text-forge-text border-forge-borderHighlight'
                      : 'text-forge-textDim border-transparent hover:text-forge-text'
                  )}
                >
                  {lvl}
                </button>
              ))}
            </div>
          )}
        </div>

        {/* Content Body */}
        <div className="flex-1 overflow-y-auto p-5 bg-forge-bg">
          {activeTab === 'output' ? (
            <section className="space-y-3">
              <div className="flex items-center justify-between gap-3"><div><h3 className="text-xs font-semibold text-forge-text">Generated CSV</h3><p className="text-[11px] text-forge-textDim mt-1">Preview reads the file written by this run.</p></div>{run.outputFiles?.length ? <button onClick={handleDownload} disabled={downloadState === 'loading'} className="px-3 py-1.5 rounded bg-forge-accent hover:bg-forge-accentHover text-white text-xs disabled:opacity-50">{downloadState === 'loading' ? 'Preparing…' : 'Download CSV'}</button> : null}</div>
              {downloadState === 'success' && <div role="status" className="text-[11px] text-emerald-300">Download started.</div>}{downloadError && <div role="alert" className="text-[11px] text-rose-300">{downloadError}</div>}
              {previewLoading ? <div role="status" className="text-xs text-forge-textMuted py-6">Loading output file…</div> : previewError ? <div role="alert" className="text-xs text-rose-300 bg-rose-500/10 border border-rose-500/30 rounded p-3">{previewError}</div> : preview ? <><div className="text-[11px] text-forge-textMuted">{preview.fileName} · {preview.rowCount} total rows{preview.truncated ? ` (showing first ${preview.previewRowCount ?? preview.rows.length} — use Download CSV for full file)` : ''} · {preview.path}</div>{preview.rowCount === 0 ? <div className="text-xs text-forge-textMuted">The output file has headers but no data rows.</div> : <div className="overflow-auto max-h-[55vh] border border-forge-border rounded"><table className="min-w-full text-left text-xs"><thead className="sticky top-0 bg-forge-panel"><tr>{preview.headers.map((header) => <th key={header} className="px-3 py-2 font-mono text-forge-textDim border-b border-forge-border">{header}</th>)}</tr></thead><tbody>{preview.rows.map((row, index) => <tr key={index} className="odd:bg-forge-surface even:bg-forge-bg">{preview.headers.map((header) => <td key={header} className="px-3 py-2 border-b border-forge-borderSubtle text-forge-text whitespace-nowrap">{row[header]}</td>)}</tr>)}</tbody></table></div>}</> : <div className="text-xs text-forge-textMuted py-6">No output CSV is available for this run.</div>}
            </section>
          ) : activeTab === 'tasks' ? (
            <div className="space-y-2">
              <div className="text-[11px] font-mono text-forge-textDim uppercase tracking-wider mb-2">
                Dependency Order & Task Durations (independent tasks may run in parallel)
              </div>
              {sequence.map((t, idx) => (
                <div
                  key={t.taskId}
                  className={cn(
                    'p-3 rounded bg-forge-surface border transition-colors',
                    t.status === 'FAILED'
                      ? 'border-rose-500/40 bg-rose-950/20'
                      : 'border-forge-border hover:border-forge-borderHighlight'
                  )}
                >
                  <div className="flex items-center justify-between gap-3">
                  <div className="flex items-center gap-3">
                    <span className="font-mono text-xs text-forge-textDim w-5 text-right">
                      {idx + 1}.
                    </span>
                    <div>
                      <div className="flex items-center gap-2">
                        <span className="text-xs font-semibold text-forge-text font-sans">
                          {t.taskName}
                        </span>
                        <span className="font-mono text-[10px] text-forge-textDim">
                          [{t.taskId}]
                        </span>
                      </div>
                      {t.errorMessage && (
                        <div className="font-mono text-[11px] text-rose-400 mt-1">
                          Error: {t.errorMessage}
                        </div>
                      )}
                    </div>
                  </div>

                  <div className="flex items-center gap-4 font-mono text-xs">
                    <span className="text-forge-textMuted">{formatDuration(t.durationMs)}</span>
                    <StatusBadge status={t.status} size="sm" />
                    <button onClick={() => setExpandedTask(expandedTask === t.taskId ? null : t.taskId)} aria-expanded={expandedTask === t.taskId} className="px-2 py-1 rounded border border-forge-border text-forge-textDim hover:text-forge-text">Details</button>
                    <button
                      onClick={() => onNavigateToTaskInGraph(run.workflowId, t.taskId)}
                      title="Inspect in DAG canvas"
                      className="p-1 rounded text-forge-textDim hover:text-forge-accent hover:bg-forge-surfaceHover transition-colors"
                    >
                      <ExternalLink className="w-3.5 h-3.5" />
                    </button>
                  </div>
                  </div>
                  {expandedTask === t.taskId && <div className="mt-3 border-t border-forge-borderSubtle pt-3 text-[11px] font-mono text-forge-textMuted"><div>Started: {t.startTime ? formatDate(t.startTime) : 'N/A'}</div>{t.result ? <pre className="mt-2 whitespace-pre-wrap break-words text-forge-text">{JSON.stringify(t.result, null, 2)}</pre> : <div className="mt-1">No execution result was recorded for this task.</div>}</div>}
                </div>
              ))}
            </div>
          ) : (
            <div className="font-mono text-[11px] space-y-1 select-text">
              {filteredLogs.map((log) => (
                <div
                  key={log.id}
                  className="flex items-start gap-2.5 py-1 px-1.5 hover:bg-forge-surface/60 rounded"
                >
                  <span className="text-forge-textDim shrink-0">{log.timestamp}</span>
                  <span
                    className={cn(
                      'px-1 py-0.2 rounded border text-[9px] uppercase tracking-wider shrink-0 font-bold',
                      log.level === 'ERROR'
                        ? 'text-rose-400 bg-rose-500/10 border-rose-500/30'
                        : log.level === 'WARN'
                        ? 'text-amber-400 bg-amber-500/10 border-amber-500/30'
                        : 'text-sky-400 bg-sky-500/10 border-sky-500/30'
                    )}
                  >
                    {log.level}
                  </span>
                  {log.taskId && (
                    <span className="text-forge-textMuted shrink-0 font-semibold text-[10px]">
                      [{log.taskId}]
                    </span>
                  )}
                  <span
                    className={cn(
                      'break-all leading-relaxed',
                      log.level === 'ERROR' ? 'text-rose-300' : 'text-forge-text'
                    )}
                  >
                    {log.message}
                  </span>
                </div>
              ))}
            </div>
          )}
        </div>

        {/* Modal Footer */}
        <div className="px-5 py-3 border-t border-forge-border bg-forge-panel flex items-center justify-between text-[11px] font-mono text-forge-textDim shrink-0">
          <span>Engine: Java FlowForge v1.0-SNAPSHOT</span>
          <button
            onClick={onClose}
            className="px-3 py-1 rounded bg-forge-surface hover:bg-forge-surfaceHover border border-forge-border text-forge-text text-xs transition-colors"
          >
            Close
          </button>
        </div>
      </div>
    </div>
  );
};
