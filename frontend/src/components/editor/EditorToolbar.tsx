import React from 'react';
import {
  Plus,
  ZoomIn,
  ZoomOut,
  Maximize2,
  MapPin,
  Terminal,
  Workflow as WorkflowIcon,
  HelpCircle,
  GitCommitHorizontal,
  ArrowRight,
  ArrowDown,
  RotateCcw,
} from 'lucide-react';
import { LayoutDirection } from '../../types/workflow';
import { cn } from '../../utils/formatters';

interface EditorToolbarProps {
  onAddTask: () => void;
  onInsertBetween: () => void;
  canInsertBetween: boolean;
  onAutoLayout: () => void;
  layoutDirection: LayoutDirection;
  onToggleLayoutDirection: () => void;
  onZoomIn: () => void;
  onZoomOut: () => void;
  onFitView: () => void;
  onResetView: () => void;
  showMinimap: boolean;
  onToggleMinimap: () => void;
  showLogs: boolean;
  onToggleLogs: () => void;
  taskCount: number;
  topologicalOrder?: string[];
  hasCycle?: boolean;
}

export const EditorToolbar: React.FC<EditorToolbarProps> = ({
  onAddTask,
  onInsertBetween,
  canInsertBetween,
  onAutoLayout,
  layoutDirection,
  onToggleLayoutDirection,
  onZoomIn,
  onZoomOut,
  onFitView,
  onResetView,
  showMinimap,
  onToggleMinimap,
  showLogs,
  onToggleLogs,
  taskCount,
  topologicalOrder,
  hasCycle = false,
}) => {
  return (
    <div className="absolute top-3 left-3 z-20 flex flex-wrap items-center gap-1 p-1 rounded-md bg-forge-surface/95 backdrop-blur-md border border-forge-border shadow-xl select-none max-w-[calc(100%-24px)]">
      <button
        type="button"
        onClick={onAddTask}
        className="flex items-center gap-1.5 px-2.5 py-1.5 rounded bg-forge-accent hover:bg-forge-accentHover text-white text-xs font-medium transition-colors"
      >
        <Plus className="w-3.5 h-3.5" />
        <span>Add Task</span>
      </button>

      <button
        type="button"
        onClick={onInsertBetween}
        disabled={!canInsertBetween}
        title={
          canInsertBetween
            ? 'Insert a task between two connected nodes'
            : 'Connect at least two tasks to insert between them'
        }
        className="flex items-center gap-1.5 px-2.5 py-1.5 rounded bg-forge-panel hover:bg-forge-surfaceHover border border-forge-border text-forge-text text-xs font-medium disabled:opacity-40 disabled:cursor-not-allowed transition-colors"
      >
        <GitCommitHorizontal className="w-3.5 h-3.5 text-emerald-400" />
        <span className="hidden sm:inline">Insert Between</span>
      </button>

      <div className="w-[1px] h-4 bg-forge-border mx-0.5" />

      <button
        type="button"
        onClick={onAutoLayout}
        disabled={hasCycle}
        title={hasCycle ? 'Resolve cycle before auto-layout' : 'Auto-arrange tasks by DAG depth'}
        className="flex items-center gap-1.5 px-2 py-1.5 rounded text-xs text-forge-textMuted hover:text-forge-text hover:bg-forge-surfaceHover disabled:opacity-40 transition-colors"
      >
        <WorkflowIcon className="w-3.5 h-3.5 text-forge-textDim" />
        <span className="hidden md:inline">Auto Layout</span>
      </button>

      <button
        type="button"
        onClick={onToggleLayoutDirection}
        title={`Switch layout direction (currently ${layoutDirection === 'LR' ? 'Left-to-Right' : 'Top-to-Bottom'})`}
        className="flex items-center gap-1 px-2 py-1.5 rounded text-[11px] font-mono text-forge-textMuted hover:text-forge-text hover:bg-forge-surfaceHover transition-colors"
      >
        {layoutDirection === 'LR' ? (
          <ArrowRight className="w-3.5 h-3.5 text-forge-accent" />
        ) : (
          <ArrowDown className="w-3.5 h-3.5 text-forge-accent" />
        )}
        <span>{layoutDirection}</span>
      </button>

      <div className="w-[1px] h-4 bg-forge-border mx-0.5" />

      <div className="flex items-center">
        <button
          type="button"
          onClick={onZoomIn}
          title="Zoom In"
          className="p-1.5 rounded text-forge-textMuted hover:text-forge-text hover:bg-forge-surfaceHover transition-colors"
        >
          <ZoomIn className="w-3.5 h-3.5" />
        </button>
        <button
          type="button"
          onClick={onZoomOut}
          title="Zoom Out"
          className="p-1.5 rounded text-forge-textMuted hover:text-forge-text hover:bg-forge-surfaceHover transition-colors"
        >
          <ZoomOut className="w-3.5 h-3.5" />
        </button>
        <button
          type="button"
          onClick={onFitView}
          title="Fit Graph to Screen"
          className="p-1.5 rounded text-forge-textMuted hover:text-forge-text hover:bg-forge-surfaceHover transition-colors"
        >
          <Maximize2 className="w-3.5 h-3.5" />
        </button>
        <button
          type="button"
          onClick={onResetView}
          title="Reset View"
          className="p-1.5 rounded text-forge-textMuted hover:text-forge-text hover:bg-forge-surfaceHover transition-colors"
        >
          <RotateCcw className="w-3.5 h-3.5" />
        </button>
      </div>

      <div className="w-[1px] h-4 bg-forge-border mx-0.5" />

      <button
        type="button"
        onClick={onToggleMinimap}
        title="Toggle Minimap"
        className={cn(
          'p-1.5 rounded transition-colors',
          showMinimap
            ? 'bg-forge-surfaceHover text-forge-accent'
            : 'text-forge-textMuted hover:text-forge-text hover:bg-forge-surfaceHover'
        )}
      >
        <MapPin className="w-3.5 h-3.5" />
      </button>

      <button
        type="button"
        onClick={onToggleLogs}
        title="Toggle Execution Logs"
        className={cn(
          'flex items-center gap-1 px-2 py-1.5 rounded text-xs transition-colors',
          showLogs
            ? 'bg-forge-surfaceHover text-forge-accent'
            : 'text-forge-textMuted hover:text-forge-text hover:bg-forge-surfaceHover'
        )}
      >
        <Terminal className="w-3.5 h-3.5" />
        <span className="hidden md:inline text-[11px]">Logs</span>
      </button>

      {topologicalOrder && topologicalOrder.length > 0 && (
        <>
          <div className="w-[1px] h-4 bg-forge-border mx-0.5" />
          <div className="hidden xl:flex items-center gap-1.5 px-2 text-[11px] font-mono text-forge-textDim">
            <span>{taskCount} tasks</span>
            <span>•</span>
            <span title={topologicalOrder.join(' → ')} className="cursor-help flex items-center gap-1">
              <span>{topologicalOrder.length} ordered</span>
              <HelpCircle className="w-3 h-3 text-forge-textDim" />
            </span>
          </div>
        </>
      )}
    </div>
  );
};
