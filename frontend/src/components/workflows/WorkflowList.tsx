import React, { useState } from 'react';
import { Search, GitBranch, Clock, ArrowUpDown, ChevronRight, Layers, Trash2 } from 'lucide-react';
import { Workflow } from '../../types/workflow';
import { StatusBadge } from '../common/StatusBadge';
import { formatDuration, formatDate, cn } from '../../utils/formatters';

interface WorkflowListProps {
  workflows: Workflow[];
  onSelectWorkflow: (id: string) => void;
  onCreateWorkflow: () => void;
  onDeleteWorkflow: (id: string) => void;
}

export const WorkflowList: React.FC<WorkflowListProps> = ({
  workflows,
  onSelectWorkflow,
  onCreateWorkflow,
  onDeleteWorkflow,
}) => {
  const [search, setSearch] = useState('');
  const [statusFilter, setStatusFilter] = useState<string>('ALL');
  const [sortBy, setSortBy] = useState<'updated' | 'name' | 'tasks' | 'duration'>('updated');
  const [sortAsc, setSortAsc] = useState(false);

  // Filter
  const filteredWorkflows = workflows.filter((w) => {
    if (statusFilter !== 'ALL') {
      if (statusFilter === 'SUCCESS' && w.lastRunStatus !== 'SUCCESS') return false;
      if (statusFilter === 'FAILED' && w.lastRunStatus !== 'FAILED') return false;
      if (statusFilter === 'PENDING' && w.lastRunStatus !== 'PENDING' && w.lastRunStatus !== undefined) return false;
    }
    if (search) {
      const q = search.toLowerCase();
      return (
        w.name.toLowerCase().includes(q) ||
        w.id.toLowerCase().includes(q) ||
        w.description.toLowerCase().includes(q) ||
        (w.tags && w.tags.some((t) => t.toLowerCase().includes(q)))
      );
    }
    return true;
  });

  // Sort
  const sortedWorkflows = [...filteredWorkflows].sort((a, b) => {
    let diff = 0;
    if (sortBy === 'name') diff = a.name.localeCompare(b.name);
    else if (sortBy === 'tasks') diff = a.tasks.length - b.tasks.length;
    else if (sortBy === 'duration') diff = (a.lastRunDurationMs || 0) - (b.lastRunDurationMs || 0);
    else diff = new Date(a.updatedAt).getTime() - new Date(b.updatedAt).getTime();
    return sortAsc ? diff : -diff;
  });

  const toggleSort = (field: 'updated' | 'name' | 'tasks' | 'duration') => {
    if (sortBy === field) {
      setSortAsc(!sortAsc);
    } else {
      setSortBy(field);
      setSortAsc(false);
    }
  };

  return (
    <div className="flex-1 flex h-full min-w-0 flex-col overflow-y-auto bg-forge-bg">
      <div className="px-5 pb-4 pt-6 md:px-8">
        <div className="ff-eyebrow mb-2">Definitions</div>
        <div className="flex flex-wrap items-end justify-between gap-3">
          <div><h1 className="text-xl font-semibold tracking-tight text-forge-text">Workflow library</h1><p className="mt-1 text-xs text-forge-textDim">Build, validate, and run dependency-aware pipelines.</p></div>
          <button type="button" onClick={onCreateWorkflow} className="ff-button ff-button-primary"><Layers className="h-4 w-4" />Create workflow</button>
        </div>
      </div>
      {/* Top Filter Bar */}
      <div className="flex shrink-0 flex-col justify-between gap-3 border-y border-forge-border bg-forge-surface/55 p-4 md:flex-row md:items-center md:px-8">
        <div className="flex items-center gap-2 flex-1 max-w-md">
          <div className="relative w-full">
            <Search className="w-3.5 h-3.5 text-forge-textDim absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              placeholder="Filter workflows by name, ID, or tag..."
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              className="ff-input py-2 pl-9 text-xs"
            />
          </div>
        </div>

        {/* Status Filters */}
        <div className="flex items-center gap-1.5 text-xs font-mono">
          <span className="text-[11px] text-forge-textDim mr-1">Status:</span>
          {['ALL', 'SUCCESS', 'FAILED', 'PENDING'].map((st) => (
            <button
              key={st}
              onClick={() => setStatusFilter(st)}
              className={cn(
                'px-2 py-1 rounded text-[11px] border transition-colors',
                statusFilter === st
                  ? 'bg-forge-surfaceHover text-forge-text border-forge-borderHighlight font-medium'
                  : 'text-forge-textDim border-transparent hover:text-forge-text'
              )}
            >
              {st}
            </button>
          ))}
        </div>
      </div>

      {/* Workflow Table Header */}
      <div className="grid min-w-[960px] grid-cols-12 border-b border-forge-border bg-forge-surface/30 px-6 py-3 font-mono text-[10px] uppercase tracking-wider text-forge-textDim">
        <div
          onClick={() => toggleSort('name')}
          className="col-span-5 flex items-center gap-1.5 cursor-pointer hover:text-forge-text"
        >
          <span>Workflow / Definition</span>
          <ArrowUpDown className="w-3 h-3 text-forge-textDim" />
        </div>
        <div
          onClick={() => toggleSort('tasks')}
          className="col-span-2 flex items-center gap-1.5 cursor-pointer hover:text-forge-text"
        >
          <span>Graph DAG</span>
          <ArrowUpDown className="w-3 h-3 text-forge-textDim" />
        </div>
        <div className="col-span-2">Last Run Status</div>
        <div
          onClick={() => toggleSort('duration')}
          className="col-span-2 flex items-center gap-1.5 cursor-pointer hover:text-forge-text"
        >
          <span>Last Duration</span>
          <ArrowUpDown className="w-3 h-3 text-forge-textDim" />
        </div>
        <div className="col-span-1 text-right">Action</div>
      </div>

      {/* Workflow Rows */}
      <div className="min-w-0 flex-1 overflow-x-auto">
      <div className="min-w-[960px] divide-y divide-forge-borderSubtle">
        {sortedWorkflows.length === 0 ? (
          <div className="py-16 text-center space-y-3">
            <GitBranch className="w-8 h-8 text-forge-textDim mx-auto" />
            <div className="text-xs font-medium text-forge-textMuted">No workflows found</div>
            <div className="text-[11px] font-mono text-forge-textDim">
              Try adjusting your search criteria or create a new pipeline.
            </div>
            <button
              onClick={onCreateWorkflow}
              className="mt-2 px-3 py-1.5 rounded bg-forge-surface hover:bg-forge-surfaceHover border border-forge-border text-xs text-forge-text font-medium"
            >
              Create Workflow
            </button>
          </div>
        ) : (
          sortedWorkflows.map((w) => (
            <div
              key={w.id}
              onClick={() => onSelectWorkflow(w.id)}
              role="button"
              tabIndex={0}
              onKeyDown={(event) => { if (event.target === event.currentTarget && (event.key === 'Enter' || event.key === ' ')) { event.preventDefault(); onSelectWorkflow(w.id); } }}
              className="group grid cursor-pointer grid-cols-12 items-center px-6 py-4 transition-colors hover:bg-forge-surfaceHover/50 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-inset focus-visible:ring-forge-accent"
            >
              {/* Name & ID */}
              <div className="col-span-5 pr-4">
                <div className="flex items-center gap-2">
                  <span className="text-xs font-semibold text-forge-text group-hover:text-forge-accent transition-colors font-sans">
                    {w.name}
                  </span>
                  <span className="font-mono text-[10px] text-forge-textDim px-1.5 py-0.2 rounded bg-forge-bg border border-forge-border">
                    {w.version}
                  </span>
                </div>
                <div className="text-[11px] text-forge-textMuted mt-0.5 line-clamp-1 font-sans">
                  {w.description}
                </div>
                <div className="flex items-center gap-2 mt-1.5">
                  <span className="font-mono text-[10px] text-forge-textDim">#{w.id}</span>
                  {w.tags && (
                    <div className="flex gap-1">
                      {w.tags.map((tag) => (
                        <span
                          key={tag}
                          className="font-mono text-[9px] text-forge-textDim px-1 py-0.2 rounded bg-forge-bg border border-forge-borderSubtle"
                        >
                          {tag}
                        </span>
                      ))}
                    </div>
                  )}
                </div>
              </div>

              {/* Tasks & Dependencies */}
              <div className="col-span-2 font-mono text-xs text-forge-textMuted">
                <div className="flex items-center gap-1.5">
                  <Layers className="w-3.5 h-3.5 text-forge-textDim" />
                  <span className="text-forge-text font-medium">{w.tasks.length} tasks</span>
                </div>
                <div className="text-[11px] text-forge-textDim mt-0.5">
                  {w.dependencies.length} directed edges
                </div>
              </div>

              {/* Status */}
              <div className="col-span-2">
                {w.lastRunStatus ? (
                  <StatusBadge status={w.lastRunStatus} size="sm" />
                ) : (
                  <span className="font-mono text-[11px] text-forge-textDim">Not run yet</span>
                )}
              </div>

              {/* Duration & Updated */}
              <div className="col-span-2 font-mono text-xs">
                <div className="text-forge-text font-medium">
                  {w.lastRunDurationMs == null ? '—' : formatDuration(w.lastRunDurationMs)}
                </div>
                <div className="text-[10px] text-forge-textDim flex items-center gap-1 mt-0.5">
                  <Clock className="w-3 h-3 text-forge-textDim shrink-0" />
                  <span className="truncate">{formatDate(w.updatedAt)}</span>
                </div>
              </div>

              {/* Open Arrow */}
              <div className="col-span-1 text-right flex justify-end">
                <button type="button" title={`Delete ${w.name}`} aria-label={`Delete workflow ${w.name}`} onClick={(event) => { event.stopPropagation(); if (window.confirm(`Delete workflow “${w.name}”? Its run history will be retained.`)) onDeleteWorkflow(w.id); }} className="w-7 h-7 rounded flex items-center justify-center text-forge-textDim hover:text-rose-300 hover:bg-rose-500/10 transition-colors"><Trash2 className="w-3.5 h-3.5" /></button>
                <div aria-hidden="true" className="w-6 h-6 rounded flex items-center justify-center text-forge-textDim group-hover:text-forge-text group-hover:bg-forge-surface transition-colors"><ChevronRight className="w-4 h-4" /></div>
              </div>
            </div>
          ))
        )}
      </div>
      </div>

      {/* Footer Info */}
      <div className="flex shrink-0 items-center justify-between border-t border-forge-border bg-forge-surface/30 px-6 py-3 font-mono text-[10px] text-forge-textDim">
        <span>Showing {sortedWorkflows.length} local workflows</span>
        <span>Workflow definitions from backend</span>
      </div>
    </div>
  );
};
