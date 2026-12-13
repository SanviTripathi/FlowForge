export type TaskStatus = 'PENDING' | 'RUNNING' | 'SUCCESS' | 'FAILED' | 'SKIPPED';

export type TaskType =
  | 'extract'
  | 'xlsx'
  | 'transform'
  | 'load'
  | 'validate'
  | 'http'
  | 'model'
  | 'report'
  | 'sql'
  | 'python'
  | 'shell';

export interface TaskRule {
  operation: string;
  column?: string;
  target?: string;
  columns?: string[];
  value?: string | number;
  values?: string[];
  dataType?: 'integer' | 'decimal' | 'boolean' | 'string';
  operator?: string;
  expression?: string;
}

export interface TaskConfig {
  handler?: string;
  query?: string;
  command?: string;
  endpoint?: string;
  url?: string;
  method?: string;
  headers?: Record<string, string>;
  queryParams?: Record<string, string>;
  body?: string;
  timeoutMs?: number;
  retries?: number;
  retryDelayMs?: number;
  onInvalidRow?: 'reject' | 'fail';
  sheetName?: string;
  sheetIndex?: number;
  headerRow?: number;
  rules?: TaskRule[];
  env?: Record<string, string>;
  parameters?: Record<string, unknown>;
}

export interface TaskDefinition {
  id: string;
  name: string;
  type: TaskType;
  description: string;
  status: TaskStatus;
  config: TaskConfig;
  executionTimeMs?: number;
  errorMessage?: string;
  result?: { type: string; outcome: string; message: string; [key: string]: unknown } | null;
  position: { x: number; y: number };
}

export interface Dependency {
  id: string;
  source: string; // Upstream (prerequisite) task ID
  target: string; // Downstream (dependent) task ID
}

export type LayoutDirection = 'LR' | 'TB';

export interface Workflow {
  id: string;
  name: string;
  description: string;
  version: string;
  tasks: TaskDefinition[];
  dependencies: Dependency[];
  updatedAt: string;
  lastRunStatus?: TaskStatus;
  lastRunDurationMs?: number;
  layoutDirection?: LayoutDirection;
  tags?: string[];
}
