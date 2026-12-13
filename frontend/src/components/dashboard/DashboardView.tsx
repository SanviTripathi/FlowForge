import React, { useMemo } from 'react';
import {
  Activity, ArrowRight, ArrowUpRight, CircleAlert, Clock3, GitBranch,
  Layers3, Plus, ShieldCheck, Workflow as WorkflowIcon,
} from 'lucide-react';
import { Workflow } from '../../types/workflow';
import { WorkflowRun } from '../../types/run';
import { formatDate, formatDuration } from '../../utils/formatters';
import { StatusBadge } from '../common/StatusBadge';

interface DashboardViewProps {
  workflows: Workflow[];
  runs: WorkflowRun[];
  loading: boolean;
  onCreateWorkflow: () => void;
  onSelectWorkflow: (id: string) => void;
  onSelectRun: (run: WorkflowRun) => void;
  onOpenRuns: () => void;
}

export const DashboardView: React.FC<DashboardViewProps> = ({
  workflows, runs, loading, onCreateWorkflow, onSelectWorkflow, onSelectRun, onOpenRuns,
}) => {
  const recentRuns = useMemo(() => [...runs].sort((a, b) =>
    new Date(b.startTime).getTime() - new Date(a.startTime).getTime()
  ).slice(0, 6), [runs]);
  const recentWorkflows = useMemo(() => [...workflows].sort((a, b) =>
    new Date(b.updatedAt).getTime() - new Date(a.updatedAt).getTime()
  ).slice(0, 5), [workflows]);

  const succeeded = runs.filter((run) => run.status === 'SUCCESS').length;
  const failed = runs.filter((run) => run.status === 'FAILED').length;
  const metrics = [
    { label: 'Workflows', value: workflows.length, caption: 'Saved locally', icon: GitBranch, tone: 'text-forge-accent', action: workflows[0] ? () => onSelectWorkflow(workflows[0].id) : onCreateWorkflow },
    { label: 'Executions', value: runs.length, caption: 'Persistent run history', icon: Activity, tone: 'text-forge-info', action: onOpenRuns },
    { label: 'Succeeded', value: succeeded, caption: runs.length ? `${Math.round((succeeded / runs.length) * 100)}% of recorded runs` : 'No runs recorded yet', icon: ShieldCheck, tone: 'text-forge-success', action: onOpenRuns },
    { label: 'Failed', value: failed, caption: failed ? 'Needs review' : 'No failed runs', icon: CircleAlert, tone: failed ? 'text-forge-danger' : 'text-forge-textDim', action: onOpenRuns },
  ];

  return (
    <div className="flex-1 min-h-0 overflow-y-auto bg-forge-bg">
      <div className="mx-auto w-full max-w-[1440px] p-5 md:p-8 xl:p-10">
        <div className="flex flex-col gap-5 sm:flex-row sm:items-end sm:justify-between">
          <div>
            <div className="ff-eyebrow mb-2">Local orchestration workspace</div>
            <h1 className="text-2xl font-semibold tracking-tight text-forge-text md:text-[30px]">Workspace overview</h1>
            <p className="mt-2 max-w-2xl text-sm leading-6 text-forge-textMuted">Monitor workflow activity, inspect recent executions, and continue building data pipelines.</p>
          </div>
          <div className="flex flex-wrap gap-2">
            <button type="button" onClick={onOpenRuns} className="ff-button">
              <Activity className="h-4 w-4 text-forge-textMuted" /> Run history
            </button>
            <button type="button" onClick={onCreateWorkflow} className="ff-button ff-button-primary">
              <Plus className="h-4 w-4" /> New workflow
            </button>
          </div>
        </div>

        <section aria-label="Workspace metrics" className="mt-8 grid grid-cols-1 gap-3 sm:grid-cols-2 xl:grid-cols-4">
          {metrics.map(({ label, value, caption, icon: Icon, tone, action }) => (
            <button key={label} type="button" onClick={action} className="ff-panel group p-4 text-left transition-colors hover:border-forge-borderHighlight hover:bg-forge-panel/80">
              <div className="flex items-center justify-between">
                <span className="text-xs font-medium text-forge-textMuted">{label}</span>
                <Icon className={`h-4 w-4 ${tone}`} />
              </div>
              <div className="mt-4 flex items-baseline gap-2">
                <span className="text-3xl font-semibold tracking-tight text-forge-text tabular-nums">{loading ? '—' : value}</span>
                <ArrowUpRight className="h-3.5 w-3.5 text-forge-textDim opacity-0 transition-opacity group-hover:opacity-100" />
              </div>
              <div className="mt-1 text-[11px] text-forge-textDim">{caption}</div>
            </button>
          ))}
        </section>

        <div className="mt-6 grid grid-cols-1 gap-4 xl:grid-cols-[minmax(0,1.45fr)_minmax(320px,0.8fr)]">
          <section className="ff-panel overflow-hidden">
            <div className="flex items-center justify-between border-b border-forge-border px-5 py-4">
              <div>
                <h2 className="text-sm font-semibold text-forge-text">Recent executions</h2>
                <p className="mt-1 text-xs text-forge-textDim">Latest activity recorded by the local engine</p>
              </div>
              <button type="button" onClick={onOpenRuns} className="inline-flex items-center gap-1 text-xs font-medium text-forge-accent hover:text-forge-accentHover">
                All runs <ArrowRight className="h-3.5 w-3.5" />
              </button>
            </div>
            {loading ? (
              <div role="status" className="px-5 py-10 text-center text-xs text-forge-textDim">Loading execution activity…</div>
            ) : recentRuns.length ? (
              <div className="divide-y divide-forge-borderSubtle">
                {recentRuns.map((run) => (
                  <button key={run.id} type="button" onClick={() => onSelectRun(run)} className="grid w-full grid-cols-[minmax(0,1fr)_auto] items-center gap-3 px-5 py-3.5 text-left transition-colors hover:bg-forge-surfaceHover/60 sm:grid-cols-[minmax(0,1fr)_auto_auto_auto]">
                    <div className="min-w-0">
                      <div className="truncate text-sm font-medium text-forge-text">{run.workflowName}</div>
                      <div className="mt-1 truncate font-mono text-[10px] text-forge-textDim">{run.id}</div>
                    </div>
                    <StatusBadge status={run.status} size="sm" />
                    <span className="hidden items-center gap-1.5 text-xs text-forge-textMuted md:flex"><Clock3 className="h-3.5 w-3.5 text-forge-textDim" />{formatDuration(run.durationMs)}</span>
                    <span className="hidden text-right text-[11px] text-forge-textDim sm:block">{formatDate(run.startTime)}</span>
                  </button>
                ))}
              </div>
            ) : (
              <div className="px-6 py-12 text-center">
                <div className="mx-auto flex h-10 w-10 items-center justify-center rounded-xl border border-forge-border bg-forge-bg text-forge-textDim"><Activity className="h-5 w-5" /></div>
                <h3 className="mt-3 text-sm font-medium text-forge-text">No execution activity yet</h3>
                <p className="mx-auto mt-1 max-w-sm text-xs leading-5 text-forge-textDim">Run a workflow to see task outcomes, duration, logs, and generated data here.</p>
              </div>
            )}
          </section>

          <section className="ff-panel overflow-hidden">
            <div className="flex items-center justify-between border-b border-forge-border px-5 py-4">
              <div>
                <h2 className="text-sm font-semibold text-forge-text">Recent workflows</h2>
                <p className="mt-1 text-xs text-forge-textDim">Recently updated definitions</p>
              </div>
              <span className="rounded-md border border-forge-border bg-forge-bg px-2 py-1 font-mono text-[10px] text-forge-textDim">{workflows.length} total</span>
            </div>
            {loading ? (
              <div role="status" className="px-5 py-10 text-center text-xs text-forge-textDim">Loading workflow definitions…</div>
            ) : recentWorkflows.length ? (
              <div className="divide-y divide-forge-borderSubtle">
                {recentWorkflows.map((workflow) => (
                  <button key={workflow.id} type="button" onClick={() => onSelectWorkflow(workflow.id)} className="flex w-full items-center gap-3 px-5 py-3.5 text-left transition-colors hover:bg-forge-surfaceHover/60">
                    <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-lg border border-forge-border bg-forge-bg text-forge-accent"><WorkflowIcon className="h-4 w-4" /></span>
                    <span className="min-w-0 flex-1">
                      <span className="block truncate text-sm font-medium text-forge-text">{workflow.name}</span>
                      <span className="mt-1 block font-mono text-[10px] text-forge-textDim">{workflow.tasks.length} tasks · updated {formatDate(workflow.updatedAt)}</span>
                    </span>
                    <Layers3 className="h-4 w-4 shrink-0 text-forge-textDim" />
                  </button>
                ))}
              </div>
            ) : (
              <div className="px-6 py-12 text-center">
                <div className="mx-auto flex h-10 w-10 items-center justify-center rounded-xl border border-forge-border bg-forge-bg text-forge-textDim"><GitBranch className="h-5 w-5" /></div>
                <h3 className="mt-3 text-sm font-medium text-forge-text">Start with a workflow</h3>
                <p className="mx-auto mt-1 max-w-xs text-xs leading-5 text-forge-textDim">Create a definition, add task handlers, and connect dependencies on the canvas.</p>
                <button type="button" onClick={onCreateWorkflow} className="ff-button ff-button-primary mt-4"><Plus className="h-4 w-4" />Create workflow</button>
              </div>
            )}
          </section>
        </div>
        <div className="mt-5 flex items-center gap-2 text-[11px] text-forge-textDim"><span className="h-1.5 w-1.5 rounded-full bg-forge-success" />Data shown here comes from the connected local FlowForge API.</div>
      </div>
    </div>
  );
};
