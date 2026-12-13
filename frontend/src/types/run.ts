import { TaskStatus } from './workflow';

export type RunStatus = TaskStatus;

export type LogLevel = 'INFO' | 'WARN' | 'ERROR' | 'DEBUG';

export interface LogEntry {
  id: string;
  timestamp: string;
  level: LogLevel;
  taskId?: string;
  message: string;
}

export interface TaskRunRecord {
  taskId: string;
  taskName: string;
  status: TaskStatus;
  startTime?: string | null;
  durationMs: number;
  errorMessage?: string;
  result?: { type: string; outcome: string; message: string; validRows?: number; inputRows?: number; outputRows?: number; rejectedRowCount?: number; outputFile?: string; [metric: string]: unknown } | null;
}

export interface WorkflowRun {
  id: string;
  workflowId: string;
  workflowName: string;
  workflowVersion: string;
  status: RunStatus;
  triggeredBy: string;
  startTime: string;
  endTime?: string;
  durationMs: number;
  taskRecords: TaskRunRecord[];
  logs: LogEntry[];
  failedTaskId?: string;
  failureReason?: string;
  inputFileName?: string;
  inputRows?: number;
  outputRows?: number;
  validRows?: number;
  rejectedRowCount?: number;
  rejectedRows?: Array<{ rowNumber: number; reason: string; values?: Record<string, string> }>;
  outputFiles?: string[];
  executionOrder?: string[];
}
