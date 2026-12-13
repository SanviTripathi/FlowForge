import React, { useState } from 'react';
import { Search, Play, ChevronRight, Trash2 } from 'lucide-react';
import { WorkflowRun } from '../../types/run';
import { StatusBadge } from '../common/StatusBadge';
import { formatDuration, formatDate, cn } from '../../utils/formatters';

interface RunsListProps {
  runs: WorkflowRun[];
  onSelectRun: (run: WorkflowRun) => void;
  onDeleteRun: (runId: string) => Promise<void>;
  onClearRunHistory: () => Promise<void>;
}

export const RunsList: React.FC<RunsListProps> = ({ runs, onSelectRun, onDeleteRun, onClearRunHistory }) => {
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState<string>('ALL');
  const [dateFilter, setDateFilter] = useState<'ALL' | '24H' | '7D' | '30D'>('ALL');
  const [sortBy, setSortBy] = useState<'newest' | 'oldest' | 'duration'>('newest');
  const [busyRunId, setBusyRunId] = useState<string | null>(null);
  const [clearing, setClearing] = useState(false);

  const deleteRun = async (run: WorkflowRun) => {
    if (!window.confirm(`Delete run ${run.id}? Its history and exclusively associated generated outputs will be deleted. Original input files will be kept.`)) return;
    setBusyRunId(run.id);
    try { await onDeleteRun(run.id); }
    finally { setBusyRunId(null); }
  };

  const clearHistory = async () => {
    if (!window.confirm(`Permanently delete all ${runs.length} run history entries and their exclusively associated generated outputs? Workflow definitions and original input files will be kept.`)) return;
    setClearing(true);
    try { await onClearRunHistory(); }
    finally { setClearing(false); }
  };

  const filteredRuns = runs.filter((r) => {
    if (statusFilter !== 'ALL' && r.status !== statusFilter) return false;
    if (dateFilter !== 'ALL') {
      const age = Date.now() - new Date(r.startTime).getTime();
      const maxAge = dateFilter === '24H' ? 86_400_000 : dateFilter === '7D' ? 604_800_000 : 2_592_000_000;
      if (!Number.isFinite(age) || age < 0 || age > maxAge) return false;
    }
    if (search) {
      const q = search.toLowerCase();
      return (
        r.id.toLowerCase().includes(q) ||
        r.workflowName.toLowerCase().includes(q) ||
        r.workflowId.toLowerCase().includes(q) ||
        r.triggeredBy.toLowerCase().includes(q)
      );
    }
    return true;
  }).sort((a, b) => sortBy === 'duration'
    ? b.durationMs - a.durationMs
    : (sortBy === 'newest' ? 1 : -1) * (new Date(a.startTime).getTime() - new Date(b.startTime).getTime())
  );

  return (
    <div className="flex-1 flex h-full min-w-0 flex-col overflow-y-auto bg-forge-bg">
      <div className="px-5 pb-4 pt-6 md:px-8">
        <div className="ff-eyebrow mb-2">Observability</div>
        <div className="flex flex-wrap items-end justify-between gap-3">
          <div><h1 className="text-xl font-semibold tracking-tight text-forge-text">Run history</h1><p className="mt-1 text-xs text-forge-textDim">Persistent execution records and generated artifacts</p></div>
          <span className="rounded-md border border-forge-border bg-forge-surface px-2.5 py-1.5 font-mono text-[10px] text-forge-textMuted">{runs.length} recorded</span>
        </div>
      </div>
      {/* Top Filter Bar */}
      <div className="flex shrink-0 flex-col justify-between gap-3 border-y border-forge-border bg-forge-surface/55 p-4 md:flex-row md:flex-wrap md:items-center md:px-8">
        <div className="flex items-center gap-2 flex-1 max-w-md">
          <div className="relative w-full">
            <Search className="w-3.5 h-3.5 text-forge-textDim absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              placeholder="Search runs by ID, workflow, trigger..."
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              className="ff-input py-2 pl-9 text-xs"
            />
          </div>
        </div>

        {/* Status Filters */}
        <div className="flex items-center gap-1.5 text-xs font-mono">
          <span className="text-[11px] text-forge-textDim mr-1">Status:</span>
          {['ALL', 'SUCCESS', 'FAILED', 'RUNNING', 'SKIPPED', 'PENDING'].map((st) => (
            <button
              key={st}
              onClick={() => setStatusFilter(st)}
              className={cn(
                'rounded-md border px-2 py-1.5 text-[10px] transition-colors',
                statusFilter === st
                  ? 'bg-forge-surfaceHover text-forge-text border-forge-borderHighlight font-medium'
                  : 'text-forge-textDim border-transparent hover:text-forge-text'
              )}
            >
              {st}
            </button>
          ))}
        </div>
        <label className="flex items-center gap-2 text-[11px] text-forge-textDim">Date
          <select aria-label="Filter runs by date" value={dateFilter} onChange={(e) => setDateFilter(e.target.value as typeof dateFilter)} className="rounded-lg border border-forge-border bg-forge-bg px-2.5 py-2 text-xs text-forge-text">
            <option value="ALL">Any time</option><option value="24H">Last 24 hours</option><option value="7D">Last 7 days</option><option value="30D">Last 30 days</option>
          </select>
        </label>
        <label className="flex items-center gap-2 text-[11px] text-forge-textDim">Sort
          <select aria-label="Sort runs" value={sortBy} onChange={(e) => setSortBy(e.target.value as typeof sortBy)} className="rounded-lg border border-forge-border bg-forge-bg px-2.5 py-2 text-xs text-forge-text">
            <option value="newest">Newest</option><option value="oldest">Oldest</option><option value="duration">Longest</option>
          </select>
        </label>
        <button
          type="button"
          onClick={clearHistory}
          disabled={runs.length === 0 || clearing || busyRunId !== null}
          className="inline-flex items-center gap-1.5 rounded-lg border border-rose-500/30 px-3 py-2 text-xs font-medium text-rose-300 transition-colors hover:bg-rose-500/10 disabled:cursor-not-allowed disabled:opacity-40"
        >
          <Trash2 className="w-3.5 h-3.5" />
          {clearing ? 'Clearing…' : 'Clear Run History'}
        </button>
      </div>

      {/* Table Header */}
      <div className="grid min-w-[980px] grid-cols-12 border-b border-forge-border bg-forge-surface/30 px-6 py-3 font-mono text-[10px] uppercase tracking-wider text-forge-textDim">
        <div className="col-span-3">Run ID / Workflow</div>
        <div className="col-span-2">Execution Status</div>
        <div className="col-span-2">Triggered By</div>
        <div className="col-span-2">Start Time</div>
        <div className="col-span-2">Duration</div>
        <div className="col-span-1 text-right">Actions</div>
      </div>

      {/* Table Rows */}
      <div className="min-w-0 flex-1 overflow-x-auto">
      <div className="min-w-[980px] divide-y divide-forge-borderSubtle">
        {filteredRuns.length === 0 ? (
          <div className="py-16 text-center space-y-2">
            <Play className="w-8 h-8 text-forge-textDim mx-auto" />
            <div className="text-xs font-medium text-forge-textMuted">
              {runs.length === 0 ? 'Run history is empty' : 'No runs match these filters'}
            </div>
            <div className="text-[11px] font-mono text-forge-textDim">
              {runs.length === 0 ? 'Run a workflow from the editor canvas to create execution history.' : 'Adjust the search or status filter to see other runs.'}
            </div>
          </div>
        ) : (
          filteredRuns.map((r) => (
            <div
              key={r.id}
              onClick={() => onSelectRun(r)}
              role="button"
              tabIndex={0}
              aria-label={`Open run ${r.id} for ${r.workflowName}`}
              onKeyDown={(event) => { if (event.target === event.currentTarget && (event.key === 'Enter' || event.key === ' ')) { event.preventDefault(); onSelectRun(r); } }}
              className="group grid cursor-pointer grid-cols-12 items-center px-6 py-4 transition-colors hover:bg-forge-surfaceHover/50"
            >
              {/* Run ID & Workflow */}
              <div className="col-span-3 pr-4">
                <div className="flex items-center gap-2">
                  <span className="font-mono text-xs font-semibold text-forge-text group-hover:text-forge-accent transition-colors">
                    {r.id}
                  </span>
                  <span className="font-mono text-[10px] text-forge-textDim px-1.5 py-0.2 rounded bg-forge-bg border border-forge-border">
                    {r.workflowVersion}
                  </span>
                </div>
                <div className="text-xs text-forge-textMuted mt-0.5 truncate font-sans">
                  {r.workflowName}
                </div>
              </div>

              {/* Status */}
              <div className="col-span-2 flex items-center gap-1.5">
                <StatusBadge status={r.status} size="sm" />
                {r.status === 'FAILED' && r.failedTaskId && (
                  <span className="text-[10px] font-mono text-rose-400 truncate max-w-[100px]" title={`Failed at ${r.failedTaskId}`}>
                    ({r.failedTaskId})
                  </span>
                )}
              </div>

              {/* Trigger */}
              <div className="col-span-2 font-mono text-xs text-forge-textMuted truncate">
                {r.triggeredBy}
              </div>

              {/* Started */}
              <div className="col-span-2 font-mono text-xs text-forge-textMuted">
                {formatDate(r.startTime)}
              </div>

              {/* Duration & Tasks */}
              <div className="col-span-2 font-mono text-xs">
                <div className="text-forge-text font-medium">
                  {formatDuration(r.durationMs)}
                </div>
                <div className="text-[10px] text-forge-textDim mt-0.5">
                  {r.taskRecords.filter((t) => t.status === 'SUCCESS').length}/{r.taskRecords.length} tasks OK
                </div>
              </div>

              {/* Open Arrow */}
              <div className="col-span-1 text-right flex justify-end items-center gap-1">
                <button
                  type="button"
                  title={`Delete run ${r.id}`}
                  aria-label={`Delete run ${r.id}`}
                  disabled={busyRunId === r.id || clearing}
                  onClick={(event) => { event.stopPropagation(); void deleteRun(r); }}
                  className="w-6 h-6 rounded flex items-center justify-center text-forge-textDim hover:text-rose-300 hover:bg-rose-500/10 disabled:opacity-40"
                >
                  <Trash2 className="w-3.5 h-3.5" />
                </button>
                <div className="w-6 h-6 rounded flex items-center justify-center text-forge-textDim group-hover:text-forge-text group-hover:bg-forge-surface transition-colors">
                  <ChevronRight className="w-4 h-4" />
                </div>
              </div>
            </div>
          ))
        )}
      </div>
      </div>

      {/* Footer Info */}
      <div className="flex shrink-0 items-center justify-between border-t border-forge-border bg-forge-surface/30 px-6 py-3 font-mono text-[10px] text-forge-textDim">
        <span>Showing {filteredRuns.length} of {runs.length} execution runs</span>
        <span>Persisted local run history (data/runs)</span>
      </div>
    </div>
  );
};
