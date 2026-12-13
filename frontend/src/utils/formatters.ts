import { clsx, type ClassValue } from 'clsx';
import { twMerge } from 'tailwind-merge';
import { TaskStatus } from '../types/workflow';

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}

export function formatDuration(ms?: number): string {
  if (ms === undefined || ms === null) return '—';
  if (ms < 1000) return `${ms}ms`;
  const sec = (ms / 1000).toFixed(1);
  if (ms < 60000) return `${sec}s`;
  const min = Math.floor(ms / 60000);
  const remainingSec = Math.round((ms % 60000) / 1000);
  return `${min}m ${remainingSec}s`;
}

export function formatTimestamp(isoString: string): string {
  try {
    const date = new Date(isoString);
    return date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false });
  } catch {
    return isoString;
  }
}

export function formatDate(isoString: string): string {
  try {
    const date = new Date(isoString);
    return date.toLocaleDateString([], { month: 'short', day: 'numeric', year: 'numeric' }) + ' ' +
           date.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', hour12: false });
  } catch {
    return isoString;
  }
}

export function getStatusTheme(status: TaskStatus) {
  switch (status) {
    case 'SUCCESS':
      return {
        bg: 'bg-forge-success/10',
        text: 'text-forge-success',
        border: 'border-forge-success/30',
        dot: 'bg-forge-success',
        label: 'Success',
      };
    case 'RUNNING':
      return {
        bg: 'bg-forge-info/10',
        text: 'text-forge-info',
        border: 'border-forge-info/30',
        dot: 'bg-forge-info animate-pulse',
        label: 'Running',
      };
    case 'FAILED':
      return {
        bg: 'bg-forge-danger/10',
        text: 'text-forge-danger',
        border: 'border-forge-danger/30',
        dot: 'bg-forge-danger',
        label: 'Failed',
      };
    case 'SKIPPED':
      return {
        bg: 'bg-forge-warning/10',
        text: 'text-forge-warning',
        border: 'border-forge-warning/30',
        dot: 'bg-forge-warning',
        label: 'Skipped',
      };
    case 'PENDING':
    default:
      return {
        bg: 'bg-slate-500/10',
        text: 'text-slate-400',
        border: 'border-slate-500/30',
        dot: 'bg-slate-400',
        label: 'Pending',
      };
  }
}
