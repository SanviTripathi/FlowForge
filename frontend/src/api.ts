/// <reference types="vite/client" />
import { Workflow } from './types/workflow';
import { WorkflowRun } from './types/run';

const base = import.meta.env.VITE_API_URL ?? '/api';

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const response = await fetch(`${base}${path}`, {
    ...init,
    headers: { 'Content-Type': 'application/json', ...init?.headers },
  });
  const body = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(body.error ?? `Request failed (${response.status})`);
  return body as T;
}

export interface DiagnosticsResponse {
  engineVersion: string;
  supportedHandlers: string[];
  checks: Record<string, { available: boolean; path: string }>;
  limits?: {
    maxUploadBytes: number;
    memoryRowLimit: number;
    maxCellChars: number;
    maxParallelTasks: number;
  };
}

export const api = {
  workflows: () => request<Workflow[]>('/workflows'),
  createWorkflow: (workflow: Workflow) =>
    request<Workflow>('/workflows', { method: 'POST', body: JSON.stringify(workflow) }),
  updateWorkflow: (workflow: Workflow) =>
    request<Workflow>(`/workflows/${encodeURIComponent(workflow.id)}`, {
      method: 'PUT',
      body: JSON.stringify(workflow),
    }),
  deleteWorkflow: (id: string) =>
    request<{ deleted: boolean; id: string; runHistoryRetained: boolean }>(
      `/workflows/${encodeURIComponent(id)}`,
      { method: 'DELETE' }
    ),
  validateWorkflow: (workflow: Workflow) =>
    request<{ valid: boolean; message: string }>(
      `/workflows/${encodeURIComponent(workflow.id)}/validate`,
      { method: 'POST', body: JSON.stringify(workflow) }
    ),
  runWorkflow: (id: string, csv?: string, fileName?: string) =>
    request<WorkflowRun>(`/workflows/${encodeURIComponent(id)}/run`, {
      method: 'POST',
      body: JSON.stringify({
        ...(csv !== undefined ? { csv } : {}),
        ...(fileName !== undefined ? { fileName } : {}),
      }),
    }),
  runWorkflowWithFile: async (id: string, file: File): Promise<WorkflowRun> => {
    const isXlsx = file.name.toLowerCase().endsWith('.xlsx');
    const contentType = isXlsx
      ? 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
      : 'text/csv';
    const response = await fetch(`${base}/workflows/${encodeURIComponent(id)}/run`, {
      method: 'POST',
      headers: {
        'Content-Type': contentType,
        'X-File-Name': file.name,
      },
      body: file,
    });
    const body = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(body.error ?? `Run failed (${response.status})`);
    return body as WorkflowRun;
  },
  runs: () => request<WorkflowRun[]>('/runs'),
  deleteRun: (id: string) =>
    request<{ deleted: boolean; id: string; artifactsDeleted: number }>(
      `/runs/${encodeURIComponent(id)}`,
      { method: 'DELETE' }
    ),
  clearRunHistory: () =>
    request<{ deletedCount: number; artifactsDeleted: number }>('/runs', { method: 'DELETE' }),
  outputPreview: (runId: string, index = 0, limit = 200) =>
    request<{
      fileName: string;
      path: string;
      headers: string[];
      rows: Array<Record<string, string>>;
      rowCount: number;
      previewRowCount?: number;
      truncated?: boolean;
    }>(`/runs/${encodeURIComponent(runId)}/output?index=${index}&limit=${limit}`),
  downloadOutput: async (runId: string, index = 0) => {
    const response = await fetch(
      `${base}/runs/${encodeURIComponent(runId)}/output/download?index=${index}`
    );
    if (!response.ok) {
      const body = await response.json().catch(() => ({}));
      throw new Error(body.error ?? `Download failed (${response.status})`);
    }
    const blob = await response.blob();
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `flowforge-${runId}.csv`;
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
  },
  diagnostics: () => request<DiagnosticsResponse>('/diagnostics'),
};
