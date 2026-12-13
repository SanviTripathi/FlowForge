import React, { useState } from 'react';
import { X, GitBranch } from 'lucide-react';
import { Workflow } from '../../types/workflow';

interface CreateWorkflowModalProps {
  isOpen: boolean;
  onClose: () => void;
  onCreateWorkflow: (newWorkflow: Workflow) => void;
  existingIds: string[];
}

export const CreateWorkflowModal: React.FC<CreateWorkflowModalProps> = ({
  isOpen,
  onClose,
  onCreateWorkflow,
  existingIds,
}) => {
  const [name, setName] = useState('');
  const [id, setId] = useState('');
  const [description, setDescription] = useState('');
  const [error, setError] = useState<string | null>(null);

  if (!isOpen) return null;

  const handleNameChange = (val: string) => {
    setName(val);
    const suggested = val.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/(^-|-$)/g, '');
    setId('wf-' + suggested);
  };

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const cleanId = id.trim().toLowerCase();
    const cleanName = name.trim();

    if (!cleanName) {
      setError('Workflow name is required');
      return;
    }
    if (!cleanId) {
      setError('Workflow ID is required');
      return;
    }
    if (existingIds.includes(cleanId)) {
      setError(`Workflow ID '${cleanId}' is already in use`);
      return;
    }

    const newWf: Workflow = {
      id: cleanId,
      name: cleanName,
      description: description.trim() || 'Custom workflow orchestration pipeline',
      version: 'v0.1.0',
      updatedAt: new Date().toISOString(),
      tasks: [],
      dependencies: [],
      tags: ['custom', 'local'],
    };

    onCreateWorkflow(newWf);
    onClose();
    setName('');
    setId('');
    setDescription('');
    setError(null);
  };

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 backdrop-blur-sm p-4 select-none">
      <div className="w-full max-w-md bg-forge-surface border border-forge-border rounded-lg shadow-2xl overflow-hidden animate-in fade-in zoom-in-95 duration-100">
        <div className="flex items-center justify-between px-4 py-3 border-b border-forge-border bg-forge-panel">
          <div className="flex items-center gap-2">
            <GitBranch className="w-4 h-4 text-forge-accent" />
            <h3 className="text-xs font-semibold text-forge-text font-sans">
              Create New Workflow
            </h3>
          </div>
          <button
            onClick={onClose}
            className="p-1 rounded text-forge-textMuted hover:text-forge-text transition-colors"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <form onSubmit={handleSubmit} className="p-4 space-y-4 text-xs">
          {error && (
            <div className="p-2.5 rounded bg-rose-500/10 border border-rose-500/30 text-rose-400 font-mono text-[11px]">
              {error}
            </div>
          )}

          <div>
            <label className="block text-[11px] font-mono uppercase tracking-wider text-forge-textDim mb-1">
              Workflow Name <span className="text-rose-400">*</span>
            </label>
            <input
              type="text"
              placeholder="e.g. Daily Payment Reconciliation"
              value={name}
              onChange={(e) => handleNameChange(e.target.value)}
              className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text font-sans focus:border-forge-accent outline-none"
            />
          </div>

          <div>
            <label className="block text-[11px] font-mono uppercase tracking-wider text-forge-textDim mb-1">
              Workflow Identifier <span className="text-rose-400">*</span>
            </label>
            <input
              type="text"
              placeholder="e.g. wf-payment-recon"
              value={id}
              onChange={(e) => setId(e.target.value)}
              className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text font-mono focus:border-forge-accent outline-none"
            />
          </div>

          <div>
            <label className="block text-[11px] font-mono uppercase tracking-wider text-forge-textDim mb-1">
              Description
            </label>
            <textarea
              rows={2}
              placeholder="What does this workflow accomplish?"
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              className="w-full px-2.5 py-1.5 rounded bg-forge-bg border border-forge-border text-xs text-forge-text font-sans focus:border-forge-accent outline-none resize-none"
            />
          </div>
          <p className="text-[11px] text-forge-textMuted">Starts with an empty workflow. Add supported tasks and connect dependencies to build your graph.</p>
          <div className="pt-3 border-t border-forge-border flex items-center justify-end gap-2">
            <button
              type="button"
              onClick={onClose}
              className="px-3 py-1.5 rounded bg-forge-surface hover:bg-forge-surfaceHover border border-forge-border text-xs text-forge-textMuted hover:text-forge-text transition-colors"
            >
              Cancel
            </button>
            <button
              type="submit"
              className="px-3.5 py-1.5 rounded bg-forge-accent hover:bg-forge-accentHover text-white text-xs font-medium transition-colors"
            >
              Initialize Workflow
            </button>
          </div>
        </form>
      </div>
    </div>
  );
};
