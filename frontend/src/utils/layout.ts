import { Dependency, LayoutDirection, TaskDefinition } from '../types/workflow';
import { validateDag } from './dag';

const NODE_WIDTH = 264;
const NODE_HEIGHT = 128;
const LR_COL_STEP = 340;
const LR_ROW_STEP = 164;
const TB_COL_STEP = 300;
const TB_ROW_STEP = 190;
const START_X = 80;
const START_Y = 80;

/**
 * Computes clean, non-overlapping DAG coordinates using longest-path layering
 * and barycenter node ordering across layers to reduce edge crossings.
 */
export function computeDagLayout(
  tasks: TaskDefinition[],
  dependencies: Dependency[],
  direction: LayoutDirection = 'LR'
): TaskDefinition[] {
  if (tasks.length === 0) return tasks;

  const validation = validateDag(
    tasks.map((t) => t.id),
    dependencies
  );
  if (validation.hasCycle) {
    return tasks;
  }

  const incoming = new Map<string, string[]>();
  const outgoing = new Map<string, string[]>();
  for (const t of tasks) {
    incoming.set(t.id, []);
    outgoing.set(t.id, []);
  }
  for (const d of dependencies) {
    if (incoming.has(d.target) && outgoing.has(d.source)) {
      incoming.get(d.target)!.push(d.source);
      outgoing.get(d.source)!.push(d.target);
    }
  }

  // Assign longest-path topological rank
  const rank = new Map<string, number>();
  for (const id of validation.topologicalOrder) {
    const preds = incoming.get(id) || [];
    if (preds.length === 0) {
      rank.set(id, 0);
    } else {
      const maxPredRank = Math.max(...preds.map((p) => rank.get(p) ?? 0));
      rank.set(id, maxPredRank + 1);
    }
  }

  const maxRank = Math.max(0, ...Array.from(rank.values()));
  const layers: string[][] = Array.from({ length: maxRank + 1 }, () => []);
  for (const id of validation.topologicalOrder) {
    layers[rank.get(id) ?? 0].push(id);
  }

  // Track order index in each layer; do 2 forward-backward barycenter sweeps to minimize crossings
  const orderInLayer = new Map<string, number>();
  const refreshOrderMap = () => {
    for (const layer of layers) {
      layer.forEach((id, idx) => orderInLayer.set(id, idx));
    }
  };
  refreshOrderMap();

  for (let sweep = 0; sweep < 2; sweep++) {
    // Forward pass
    for (let r = 1; r <= maxRank; r++) {
      layers[r].sort((a, b) => {
        const baryA = averageNeighborOrder(incoming.get(a) || [], orderInLayer, a);
        const baryB = averageNeighborOrder(incoming.get(b) || [], orderInLayer, b);
        if (baryA !== baryB) return baryA - baryB;
        return a.localeCompare(b);
      });
      layers[r].forEach((id, idx) => orderInLayer.set(id, idx));
    }
    // Backward pass
    for (let r = maxRank - 1; r >= 0; r--) {
      layers[r].sort((a, b) => {
        const baryA = averageNeighborOrder(outgoing.get(a) || [], orderInLayer, a);
        const baryB = averageNeighborOrder(outgoing.get(b) || [], orderInLayer, b);
        if (baryA !== baryB) return baryA - baryB;
        return a.localeCompare(b);
      });
      layers[r].forEach((id, idx) => orderInLayer.set(id, idx));
    }
  }

  const maxLayerSize = Math.max(1, ...layers.map((l) => l.length));
  const positions = new Map<string, { x: number; y: number }>();

  for (let r = 0; r <= maxRank; r++) {
    const layer = layers[r];
    if (direction === 'LR') {
      const totalHeight = (maxLayerSize - 1) * LR_ROW_STEP + NODE_HEIGHT;
      const layerHeight = (layer.length - 1) * LR_ROW_STEP + NODE_HEIGHT;
      const offsetY = START_Y + Math.max(0, (totalHeight - layerHeight) / 2);
      layer.forEach((id, idx) => {
        positions.set(id, {
          x: Math.round(START_X + r * LR_COL_STEP),
          y: Math.round(offsetY + idx * LR_ROW_STEP),
        });
      });
    } else {
      const totalWidth = (maxLayerSize - 1) * TB_COL_STEP + NODE_WIDTH;
      const layerWidth = (layer.length - 1) * TB_COL_STEP + NODE_WIDTH;
      const offsetX = START_X + Math.max(0, (totalWidth - layerWidth) / 2);
      layer.forEach((id, idx) => {
        positions.set(id, {
          x: Math.round(offsetX + idx * TB_COL_STEP),
          y: Math.round(START_Y + r * TB_ROW_STEP),
        });
      });
    }
  }

  return tasks.map((task) => ({
    ...task,
    position: positions.get(task.id) ?? task.position,
  }));
}

function averageNeighborOrder(neighbors: string[], orderMap: Map<string, number>, fallbackId: string): number {
  if (neighbors.length === 0) return orderMap.get(fallbackId) ?? 0;
  let sum = 0;
  for (const n of neighbors) sum += orderMap.get(n) ?? 0;
  return sum / neighbors.length;
}
