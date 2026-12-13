import React, { useEffect, useState } from 'react';
import { Settings, Terminal, RefreshCw, Check, AlertCircle } from 'lucide-react';
import { api } from '../../api';

interface SettingsViewProps { onResetFactoryData: () => void; onWorkspaceNameSaved: (name: string) => void; }

export const SettingsView: React.FC<SettingsViewProps> = ({ onResetFactoryData, onWorkspaceNameSaved }) => {
  const [workspaceName, setWorkspaceName] = useState(() => localStorage.getItem('flowforge.workspaceLabel') || 'Local workspace');
  const [saved, setSaved] = useState(false);
  const [diagnostics, setDiagnostics] = useState<Awaited<ReturnType<typeof api.diagnostics>> | null>(null);
  const [diagnosticError, setDiagnosticError] = useState<string | null>(null);
  const [checking, setChecking] = useState(true);

  const loadDiagnostics = () => {
    setChecking(true); setDiagnosticError(null);
    api.diagnostics().then(setDiagnostics).catch((error: Error) => setDiagnosticError(error.message)).finally(() => setChecking(false));
  };
  useEffect(loadDiagnostics, []);

  const handleSave = () => {
    localStorage.setItem('flowforge.workspaceLabel', workspaceName.trim() || 'Local workspace');
    setWorkspaceName(workspaceName.trim() || 'Local workspace');
    onWorkspaceNameSaved(workspaceName.trim() || 'Local workspace');
    setSaved(true); window.setTimeout(() => setSaved(false), 1500);
  };

  return <div className="flex-1 flex h-full min-w-0 flex-col overflow-y-auto bg-forge-bg p-5 md:p-8">
    <div className="mb-6 max-w-5xl"><div className="ff-eyebrow mb-2">Runtime</div><h1 className="text-xl font-semibold tracking-tight text-forge-text">Settings</h1><p className="mt-1 text-xs text-forge-textMuted">Local display preferences, execution policies, and backend diagnostics.</p></div>
    <div className="space-y-6 text-xs">
      <section className="p-4 rounded-lg bg-forge-surface border border-forge-border space-y-4">
        <div className="font-mono text-[11px] uppercase tracking-wider text-forge-textDim flex items-center gap-1.5"><Settings className="w-3.5 h-3.5 text-forge-accent" />Workspace Profile</div>
        <label className="block max-w-md"><span className="block text-[11px] font-mono text-forge-textDim mb-1">Workspace label (saved in this browser)</span><input value={workspaceName} onChange={(e) => setWorkspaceName(e.target.value)} className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text font-mono focus:border-forge-accent outline-none" /></label>
        <div className="p-3 rounded bg-amber-500/5 border border-amber-500/20 text-[11px] text-amber-200">Environment switching is unavailable. Production, Staging, and Dev Sandbox do not have separate data stores or execution policies.</div>
      </section>
      <section className="p-4 rounded-lg bg-forge-surface border border-forge-border space-y-3">
        <div className="font-mono text-[11px] uppercase tracking-wider text-forge-textDim flex items-center gap-1.5"><Terminal className="w-3.5 h-3.5 text-forge-accent" />Execution Engine Policy</div>
        <div className="text-[11px] text-forge-textMuted leading-relaxed">Tasks follow dependency order; independent branches can run concurrently, and failed dependencies mark downstream tasks as SKIPPED. HTTP requests enforce configured timeout, retry, and SSRF protection policies; large CSV/XLSX inputs stream with bounded memory spillover.</div>
        <div className="rounded border border-forge-borderSubtle bg-forge-bg p-2.5 font-mono text-[11px] text-forge-text">
          Engine: Java {diagnostics?.engineVersion ?? '1.0-SNAPSHOT'} · Max parallel tasks: {diagnostics?.limits?.maxParallelTasks ?? 4} · Memory row spill threshold: {diagnostics?.limits?.memoryRowLimit ?? 2000} · Max upload: {diagnostics?.limits?.maxUploadBytes ? `${Math.round(diagnostics.limits.maxUploadBytes / (1024 * 1024))} MB` : '128 MB'}
        </div>
      </section>
      <section className="p-4 rounded-lg bg-forge-surface border border-forge-border space-y-3">
        <div className="font-mono text-[11px] uppercase tracking-wider text-forge-textDim flex items-center justify-between"><span className="flex items-center gap-1.5"><Terminal className="w-3.5 h-3.5 text-forge-accent" />System Diagnostics</span><button onClick={loadDiagnostics} disabled={checking} className="px-2 py-1 rounded border border-forge-border text-forge-textDim hover:text-forge-text disabled:opacity-50">{checking ? 'Checking…' : 'Refresh checks'}</button></div>
        {checking && <div role="status" className="text-forge-textMuted">Checking the backend and configured data directories…</div>}
        {diagnosticError && <div role="alert" className="flex gap-2 text-rose-300"><AlertCircle className="w-4 h-4" />{diagnosticError}</div>}
        {diagnostics && <><div className="grid grid-cols-1 md:grid-cols-2 gap-2 font-mono text-[11px]"><div className="p-2.5 rounded bg-forge-bg border border-forge-borderSubtle"><span className="block text-forge-textDim text-[9px] uppercase">Engine Version</span><span className="text-forge-text font-semibold">{diagnostics.engineVersion}</span></div><div className="p-2.5 rounded bg-forge-bg border border-forge-borderSubtle"><span className="block text-forge-textDim text-[9px] uppercase">Supported handlers</span><span className="text-forge-text font-semibold">{diagnostics.supportedHandlers.join(', ')}</span></div></div><div className="space-y-1">{Object.entries(diagnostics.checks).map(([name, check]) => <div key={name} className="flex flex-wrap justify-between gap-2 rounded bg-forge-bg border border-forge-borderSubtle px-2.5 py-2"><span className={check.available ? 'text-emerald-300' : 'text-rose-300'}>{name}: {check.available ? 'available and writable' : 'unavailable or not writable'}</span><span className="text-forge-textDim break-all">{check.path}</span></div>)}</div></>}
      </section>
      <div className="pt-2 flex items-center justify-between"><button onClick={() => { if (confirm('Reload workflows and execution history from the backend?')) onResetFactoryData(); }} className="flex items-center gap-1.5 px-3 py-1.5 rounded bg-forge-surface hover:bg-forge-surfaceHover border border-forge-border text-forge-textMuted text-xs"><RefreshCw className="w-3.5 h-3.5" />Refresh Backend Data</button><button onClick={handleSave} className="flex items-center gap-1.5 px-4 py-1.5 rounded bg-forge-accent hover:bg-forge-accentHover text-white text-xs font-medium">{saved && <Check className="w-3.5 h-3.5" />}{saved ? 'Saved' : 'Save Workspace Label'}</button></div>
    </div>
  </div>;
};
