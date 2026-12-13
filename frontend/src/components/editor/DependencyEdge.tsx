import React from 'react';
import {
  BaseEdge,
  EdgeLabelRenderer,
  EdgeProps,
  getSmoothStepPath,
} from '@xyflow/react';
import { Plus, X } from 'lucide-react';

export interface DependencyEdgeData {
  sourceId: string;
  targetId: string;
  isCyclic?: boolean;
  onInsertOnEdge?: (sourceId: string, targetId: string) => void;
  onRemoveEdge?: (sourceId: string, targetId: string) => void;
}

export const DependencyEdge: React.FC<EdgeProps> = ({
  id,
  sourceX,
  sourceY,
  targetX,
  targetY,
  sourcePosition,
  targetPosition,
  style,
  markerEnd,
  selected,
  data,
}) => {
  const edgeData = data as unknown as DependencyEdgeData | undefined;
  const [edgePath, labelX, labelY] = getSmoothStepPath({
    sourceX,
    sourceY,
    sourcePosition,
    targetX,
    targetY,
    targetPosition,
    borderRadius: 8,
  });

  return (
    <>
      <BaseEdge id={id} path={edgePath} markerEnd={markerEnd} style={style} />
      {edgeData && (
        <EdgeLabelRenderer>
          <div
            style={{
              position: 'absolute',
              transform: `translate(-50%, -50%) translate(${labelX}px,${labelY}px)`,
              pointerEvents: 'all',
            }}
            className={`nodrag nopan flex items-center gap-0.5 rounded-full border px-1 py-0.5 shadow-md transition-opacity ${
              selected
                ? 'bg-forge-surface border-forge-accent opacity-100 z-20'
                : 'bg-forge-panel/90 border-forge-border opacity-80 hover:opacity-100 hover:border-forge-accent'
            }`}
          >
            <button
              type="button"
              title={`Insert task between ${edgeData.sourceId} and ${edgeData.targetId}`}
              aria-label={`Insert task between ${edgeData.sourceId} and ${edgeData.targetId}`}
              onClick={(e) => {
                e.stopPropagation();
                edgeData.onInsertOnEdge?.(edgeData.sourceId, edgeData.targetId);
              }}
              className="p-0.5 rounded-full text-forge-textMuted hover:text-emerald-300 hover:bg-emerald-500/20 transition-colors"
            >
              <Plus className="w-3 h-3" />
            </button>
            {selected && (
              <button
                type="button"
                title={`Remove edge ${edgeData.sourceId} → ${edgeData.targetId}`}
                aria-label={`Remove dependency from ${edgeData.sourceId} to ${edgeData.targetId}`}
                onClick={(e) => {
                  e.stopPropagation();
                  edgeData.onRemoveEdge?.(edgeData.sourceId, edgeData.targetId);
                }}
                className="p-0.5 rounded-full text-forge-textMuted hover:text-rose-300 hover:bg-rose-500/20 transition-colors"
              >
                <X className="w-3 h-3" />
              </button>
            )}
          </div>
        </EdgeLabelRenderer>
      )}
    </>
  );
};
