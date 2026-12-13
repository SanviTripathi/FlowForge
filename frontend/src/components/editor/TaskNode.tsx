import React, { memo } from 'react';
import { Handle, Position, NodeProps } from '@xyflow/react';
import {
  Database,
  CheckSquare,
  Terminal,
  FileText,
  Cpu,
  Upload,
  Globe,
  AlertTriangle,
  FileSpreadsheet,
} from 'lucide-react';
import { LayoutDirection, TaskDefinition, TaskType } from '../../types/workflow';
import { getStatusTheme, formatDuration, cn } from '../../utils/formatters';

const TYPE_ICONS: Record<TaskType, React.ElementType> = {
  extract: Database,
  xlsx: FileSpreadsheet,
  validate: CheckSquare,
  transform: Cpu,
  load: Upload,
  report: FileText,
  sql: Database,
  python: Terminal,
  http: Globe,
  shell: Terminal,
  model: Cpu,
};

export interface TaskNodeData extends TaskDefinition {
  isCyclic?: boolean;
  layoutDirection?: LayoutDirection;
  hasConfigIssue?: boolean;
}

export const TaskNode = memo(({ data, selected }: NodeProps) => {
  const nodeData = data as unknown as TaskNodeData;
  const theme = getStatusTheme(nodeData.status);
  const Icon = TYPE_ICONS[nodeData.type] || Terminal;
  const isVertical = nodeData.layoutDirection === 'TB';

  const ruleCount = Array.isArray(nodeData.config?.rules) ? nodeData.config.rules.length : 0;

  return (
    <div
      className={cn(
        'w-[264px] rounded-xl bg-forge-surface border transition-colors duration-150 select-none shadow-panel',
        selected
          ? 'border-forge-accent ring-2 ring-forge-accent/25 bg-forge-panel'
          : nodeData.isCyclic
          ? 'border-amber-500/80 bg-amber-950/20'
          : nodeData.hasConfigIssue
          ? 'border-rose-500/60'
          : 'border-forge-border hover:border-forge-borderHighlight',
        nodeData.status === 'RUNNING' && 'border-sky-500/80',
        nodeData.status === 'SKIPPED' && 'opacity-75'
      )}
    >
      <Handle
        type="target"
        position={isVertical ? Position.Top : Position.Left}
        className={cn(
          '!w-3 !h-3 !bg-forge-borderHighlight !border-2 !border-forge-surface hover:!bg-forge-accent transition-colors',
          isVertical ? '!-top-1.5' : '!-left-1.5'
        )}
      />

      {/* Node Header */}
      <div className="flex items-center justify-between rounded-t-xl border-b border-forge-border bg-forge-panel/60 px-3 py-2.5">
        <div className="flex items-center gap-1.5 min-w-0">
          <Icon className="h-4 w-4 shrink-0 text-forge-accent" />
          <span className="max-w-[115px] truncate font-mono text-[10px] text-forge-textDim" title={nodeData.id}>
            {nodeData.id}
          </span>
        </div>

        <div className="flex items-center gap-1 shrink-0">
          {nodeData.isCyclic && (
            <span title="In a circular dependency cycle">
              <AlertTriangle className="w-3 h-3 text-amber-400" />
            </span>
          )}
          <span
            className={cn(
              'px-1.5 py-0.2 rounded text-[10px] font-mono uppercase tracking-wider border flex items-center gap-1',
              theme.bg,
              theme.text,
              theme.border
            )}
          >
            <span className={cn('w-1.5 h-1.5 rounded-full', theme.dot)} />
            <span>{nodeData.status}</span>
          </span>
        </div>
      </div>

      {/* Node Body */}
      <div className="p-3.5">
        <div className="truncate text-sm font-semibold leading-tight text-forge-text" title={nodeData.name}>
          {nodeData.name}
        </div>
        <div className="mt-1.5 line-clamp-2 min-h-8 font-sans text-[11px] leading-4 text-forge-textMuted">
          {nodeData.description || 'No description provided'}
        </div>

        {/* Footer */}
        <div className="mt-2.5 pt-2 border-t border-forge-borderSubtle flex items-center justify-between text-[10px] font-mono gap-2">
          <div className="flex items-center gap-1.5 shrink-0">
            <span className="text-forge-textDim uppercase">{nodeData.type}</span>
            {(nodeData.type === 'validate' || nodeData.type === 'transform') && (
              <span className="px-1 rounded bg-forge-bg border border-forge-borderSubtle text-forge-textMuted">
                {ruleCount} {ruleCount === 1 ? 'rule' : 'rules'}
              </span>
            )}
          </div>
          {nodeData.errorMessage ? (
            <span
              className={cn(
                'truncate max-w-[130px]',
                nodeData.status === 'SKIPPED' ? 'text-amber-300' : 'text-rose-400'
              )}
              title={nodeData.errorMessage}
            >
              {nodeData.status === 'SKIPPED' ? 'Skipped' : `Failed: ${nodeData.errorMessage}`}
            </span>
          ) : (
            <span className="text-forge-textDim">
              {nodeData.executionTimeMs !== undefined ? formatDuration(nodeData.executionTimeMs) : '—'}
            </span>
          )}
        </div>
      </div>

      <Handle
        type="source"
        position={isVertical ? Position.Bottom : Position.Right}
        className={cn(
          '!w-3 !h-3 !bg-forge-borderHighlight !border-2 !border-forge-surface hover:!bg-forge-accent transition-colors',
          isVertical ? '!-bottom-1.5' : '!-right-1.5'
        )}
      />
    </div>
  );
});

TaskNode.displayName = 'TaskNode';
