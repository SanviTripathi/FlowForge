import React from 'react';
import { Search, ChevronRight, Play, RotateCcw, AlertCircle, CheckCircle2, Trash2 } from 'lucide-react';
import { NavTab } from './Sidebar';
import { Workflow } from '../../types/workflow';
import { DagValidationResult } from '../../utils/dag';

interface HeaderProps {
  currentTab: NavTab;
  activeWorkflow: Workflow | null;
  onNavigateToWorkflows: () => void;
  onOpenCommandPalette: () => void;
  // In editor mode:
  dagValidation?: DagValidationResult;
  isExecuting?: boolean;
  onRunWorkflow?: () => void;
  onResetWorkflow?: () => void;
  onDeleteWorkflow?: (id: string) => void;
}

export const Header: React.FC<HeaderProps> = ({
  currentTab,
  activeWorkflow,
  onNavigateToWorkflows,
  onOpenCommandPalette,
  dagValidation,
  isExecuting = false,
  onRunWorkflow,
  onResetWorkflow,
  onDeleteWorkflow,
}) => {
  return (
    <header className="z-30 flex h-14 shrink-0 items-center justify-between border-b border-forge-border bg-forge-surface px-4 md:px-6 select-none">
      {/* Breadcrumbs */}
      <div className="flex items-center gap-1.5 text-xs">
        <span className="text-forge-textDim font-mono">flowforge</span>
        <ChevronRight className="w-3.5 h-3.5 text-forge-borderHighlight" />
        
        {activeWorkflow ? (
          <>
            <button
              onClick={onNavigateToWorkflows}
              className="text-forge-textMuted hover:text-forge-text transition-colors"
            >
              Workflows
            </button>
            <ChevronRight className="w-3.5 h-3.5 text-forge-borderHighlight" />
            <span className="text-forge-text font-medium truncate max-w-xs">
              {activeWorkflow.name}
            </span>
            <span className="font-mono text-[10px] text-forge-textDim px-1.5 py-0.5 rounded bg-forge-bg border border-forge-border ml-1">
              {activeWorkflow.version}
            </span>
          </>
        ) : (
          <span className="text-forge-text font-medium capitalize">
            {currentTab === 'catalog' ? 'Task Catalog' : currentTab}
          </span>
        )}
      </div>

      {/* Center/Right Actions */}
      <div className="flex items-center gap-2.5">
        {/* Quick Search Shortcut */}
        <button
          onClick={onOpenCommandPalette}
          type="button"
          aria-label="Open quick search (Ctrl or Command plus K)"
          title="Quick search"
          className="flex items-center gap-2 rounded-lg border border-forge-border bg-forge-bg px-2.5 py-1.5 text-xs text-forge-textMuted transition-colors hover:border-forge-borderHighlight hover:text-forge-text"
        >
          <Search className="w-3.5 h-3.5 text-forge-textDim" />
          <span className="text-[11px] text-forge-textDim">Search workflows, tasks...</span>
          <kbd className="font-mono text-[10px] bg-forge-surface border border-forge-border rounded px-1 py-0.2 text-forge-textDim ml-1">
            ⌘K
          </kbd>
        </button>

        {/* Page-Specific Actions */}
        {activeWorkflow ? (
          <div className="flex items-center gap-2 pl-2 border-l border-forge-border">
            {/* DAG Cycle / Validation Indicator */}
            {dagValidation && (
              <div className="flex items-center gap-1.5 px-2 py-1 rounded text-[11px] font-mono border">
                {dagValidation.hasCycle ? (
                  <span className="flex items-center gap-1 text-amber-400 bg-amber-500/10 border-amber-500/30 px-1.5 py-0.5 rounded">
                    <AlertCircle className="w-3 h-3 text-amber-400" />
                    <span>Cycle Detected</span>
                  </span>
                ) : (
                  <span className="flex items-center gap-1 text-emerald-400 bg-emerald-500/10 border-emerald-500/30 px-1.5 py-0.5 rounded">
                    <CheckCircle2 className="w-3 h-3 text-emerald-400" />
                    <span>DAG Valid</span>
                  </span>
                )}
              </div>
            )}

            {/* Reset State */}
            {onResetWorkflow && (
              <button
                onClick={onResetWorkflow}
                disabled={isExecuting}
                className="flex items-center gap-1.5 px-2.5 py-1 rounded bg-forge-surface border border-forge-border text-xs text-forge-textMuted hover:text-forge-text hover:bg-forge-surfaceHover disabled:opacity-50 transition-colors"
                title="Reset all tasks to PENDING"
              >
                <RotateCcw className="w-3 h-3 text-forge-textDim" />
                <span>Reset</span>
              </button>
            )}

            {/* Delete Workflow */}
            {onDeleteWorkflow && (
              <button
                onClick={() => {
                  if (window.confirm(`Delete workflow "${activeWorkflow.name}"? Its run history will be retained.`)) {
                    onDeleteWorkflow(activeWorkflow.id);
                  }
                }}
                disabled={isExecuting}
                className="flex items-center gap-1.5 px-2.5 py-1 rounded bg-forge-surface border border-forge-border text-xs text-rose-400 hover:text-rose-300 hover:bg-rose-500/10 disabled:opacity-50 transition-colors"
                title="Delete workflow"
              >
                <Trash2 className="w-3 h-3 text-rose-400" />
                <span className="hidden sm:inline">Delete</span>
              </button>
            )}

            {/* Run Workflow */}
            {onRunWorkflow && (
              <button
                onClick={onRunWorkflow}
                disabled={isExecuting || (dagValidation && dagValidation.hasCycle)}
                className="flex items-center gap-1.5 px-3 py-1 rounded bg-forge-accent hover:bg-forge-accentHover text-white text-xs font-medium shadow-sm disabled:opacity-50 transition-colors"
              >
                <Play className="w-3 h-3 fill-current" />
                <span>{isExecuting ? 'Running...' : 'Run Workflow'}</span>
              </button>
            )}
          </div>
        ) : null}
      </div>
    </header>
  );
};
