import React, { useState, useEffect } from 'react';
import { Search, GitBranch, Play, BookOpen, Settings, Plus, X, LayoutDashboard } from 'lucide-react';
import { Workflow } from '../../types/workflow';

interface CommandPaletteProps {
  isOpen: boolean;
  onClose: () => void;
  workflows: Workflow[];
  onSelectWorkflow: (workflowId: string) => void;
  onNavigate: (view: 'dashboard' | 'workflows' | 'runs' | 'catalog' | 'settings') => void;
  onOpenCreateModal: () => void;
}

export const CommandPalette: React.FC<CommandPaletteProps> = ({
  isOpen,
  onClose,
  workflows,
  onSelectWorkflow,
  onNavigate,
  onOpenCreateModal,
}) => {
  const [query, setQuery] = useState('');

  useEffect(() => {
    const handleKeyDown = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        if (isOpen) {
          onClose();
        }
      } else if (e.key === 'Escape' && isOpen) {
        onClose();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isOpen, onClose]);

  if (!isOpen) return null;

  const filteredWorkflows = workflows.filter(
    (w) =>
      w.name.toLowerCase().includes(query.toLowerCase()) ||
      w.id.toLowerCase().includes(query.toLowerCase())
  );

  return (
    <div className="fixed inset-0 z-50 flex items-start justify-center pt-20 bg-black/60 backdrop-blur-sm p-4">
      <div className="w-full max-w-xl bg-forge-surface border border-forge-border rounded-lg shadow-2xl overflow-hidden animate-in fade-in zoom-in-95 duration-100">
        <div className="flex items-center px-4 py-3 border-b border-forge-border gap-2.5">
          <Search className="w-4 h-4 text-forge-textMuted" />
          <input
            type="text"
            autoFocus
            placeholder="Type a command or search workflows..."
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            className="w-full bg-transparent text-sm text-forge-text placeholder:text-forge-textDim outline-none font-sans"
          />
          <button
            onClick={onClose}
            className="p-1 hover:bg-forge-surfaceHover rounded text-forge-textMuted"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="max-h-80 overflow-y-auto p-2 divide-y divide-forge-borderSubtle">
          {/* Quick Actions */}
          <div className="pb-2">
            <div className="px-2 py-1 text-[11px] font-mono uppercase tracking-wider text-forge-textDim">
              Navigation & Actions
            </div>
            <button
              onClick={() => { onNavigate('dashboard'); onClose(); }}
              className="w-full flex items-center gap-2.5 px-2.5 py-1.5 text-xs text-forge-text hover:bg-forge-surfaceHover rounded text-left"
            >
              <LayoutDashboard className="w-3.5 h-3.5 text-forge-textMuted" />
              <span>Go to Overview</span>
            </button>
            <button
              onClick={() => {
                onOpenCreateModal();
                onClose();
              }}
              className="w-full flex items-center gap-2.5 px-2.5 py-1.5 text-xs text-forge-text hover:bg-forge-surfaceHover rounded text-left"
            >
              <Plus className="w-3.5 h-3.5 text-forge-accent" />
              <span>Create New Workflow</span>
            </button>
            <button
              onClick={() => {
                onNavigate('workflows');
                onClose();
              }}
              className="w-full flex items-center gap-2.5 px-2.5 py-1.5 text-xs text-forge-text hover:bg-forge-surfaceHover rounded text-left"
            >
              <GitBranch className="w-3.5 h-3.5 text-forge-textMuted" />
              <span>Go to Workflows</span>
            </button>
            <button
              onClick={() => {
                onNavigate('runs');
                onClose();
              }}
              className="w-full flex items-center gap-2.5 px-2.5 py-1.5 text-xs text-forge-text hover:bg-forge-surfaceHover rounded text-left"
            >
              <Play className="w-3.5 h-3.5 text-forge-textMuted" />
              <span>Go to Execution Runs</span>
            </button>
            <button
              onClick={() => {
                onNavigate('catalog');
                onClose();
              }}
              className="w-full flex items-center gap-2.5 px-2.5 py-1.5 text-xs text-forge-text hover:bg-forge-surfaceHover rounded text-left"
            >
              <BookOpen className="w-3.5 h-3.5 text-forge-textMuted" />
              <span>Open Task Catalog</span>
            </button>
            <button
              onClick={() => {
                onNavigate('settings');
                onClose();
              }}
              className="w-full flex items-center gap-2.5 px-2.5 py-1.5 text-xs text-forge-text hover:bg-forge-surfaceHover rounded text-left"
            >
              <Settings className="w-3.5 h-3.5 text-forge-textMuted" />
              <span>Workspace Settings</span>
            </button>
          </div>

          {/* Workflows */}
          {filteredWorkflows.length > 0 && (
            <div className="pt-2">
              <div className="px-2 py-1 text-[11px] font-mono uppercase tracking-wider text-forge-textDim">
                Workflows
              </div>
              {filteredWorkflows.map((w) => (
                <button
                  key={w.id}
                  onClick={() => {
                    onSelectWorkflow(w.id);
                    onClose();
                  }}
                  className="w-full flex items-center justify-between px-2.5 py-1.5 text-xs text-forge-text hover:bg-forge-surfaceHover rounded text-left"
                >
                  <div className="flex items-center gap-2">
                    <GitBranch className="w-3.5 h-3.5 text-forge-textMuted" />
                    <span className="font-medium">{w.name}</span>
                  </div>
                  <span className="font-mono text-[11px] text-forge-textDim">{w.id}</span>
                </button>
              ))}
            </div>
          )}
        </div>

        <div className="px-4 py-2 border-t border-forge-border bg-forge-bg flex items-center justify-between text-[11px] font-mono text-forge-textDim">
          <span>Navigate with mouse or keyboard</span>
          <span>ESC to close</span>
        </div>
      </div>
    </div>
  );
};
