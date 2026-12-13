import React, { useState } from 'react';
import { Search, Code, Terminal, Copy, Check } from 'lucide-react';
import { TASK_CATALOG, SUPPORTED_TEMPLATE_IDS } from '../../data/taskCatalog';
import { TaskTypeDefinition } from '../../types/catalog';
import { cn } from '../../utils/formatters';


interface TaskCatalogViewProps {
  onUseTemplateInWorkflow: (tpl: TaskTypeDefinition) => void;
}

export const TaskCatalogView: React.FC<TaskCatalogViewProps> = ({ onUseTemplateInWorkflow }) => {
  const [search, setSearch] = useState('');
  const [selectedCategory, setSelectedCategory] = useState<string>('ALL');
  const [copiedId, setCopiedId] = useState<string | null>(null);

  const categories = ['ALL', 'Ingestion', 'Compute & Transform', 'Validation', 'Storage & Export', 'Integration'];

  const filtered = TASK_CATALOG.filter((t) => {
    if (selectedCategory !== 'ALL' && t.category !== selectedCategory) return false;
    if (search) {
      const q = search.toLowerCase();
      return (
        t.name.toLowerCase().includes(q) ||
        t.description.toLowerCase().includes(q) ||
        t.type.toLowerCase().includes(q)
      );
    }
    return true;
  });

  const handleCopyCode = (id: string, snippet: string) => {
    navigator.clipboard.writeText(snippet);
    setCopiedId(id);
    setTimeout(() => setCopiedId(null), 1500);
  };

  return (
    <div className="flex-1 flex h-full min-w-0 flex-col overflow-y-auto bg-forge-bg">
      <div className="px-5 pb-4 pt-6 md:px-8">
        <div className="ff-eyebrow mb-2">Discover</div>
        <h1 className="text-xl font-semibold tracking-tight text-forge-text">Task catalog</h1>
        <p className="mt-1 text-xs text-forge-textDim">Explore configured task templates and see which handlers are available in this runtime.</p>
      </div>
      {/* Search & Categories Bar */}
      <div className="flex shrink-0 flex-col justify-between gap-3 border-y border-forge-border bg-forge-surface/55 p-4 md:flex-row md:items-center md:px-8">
        <div className="flex items-center gap-2 flex-1 max-w-md">
          <div className="relative w-full">
            <Search className="w-3.5 h-3.5 text-forge-textDim absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              type="text"
              placeholder="Search task templates by name, type, description..."
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              className="ff-input py-2 pl-9 text-xs"
            />
          </div>
        </div>

        {/* Category Filter Pills */}
        <div className="flex items-center gap-1.5 text-xs font-mono flex-wrap">
          <span className="text-[11px] text-forge-textDim mr-1">Category:</span>
          {categories.map((cat) => (
            <button
              key={cat}
              onClick={() => setSelectedCategory(cat)}
              className={cn(
                'px-2 py-1 rounded text-[11px] border transition-colors',
                selectedCategory === cat
                  ? 'bg-forge-surfaceHover text-forge-text border-forge-borderHighlight font-medium'
                  : 'text-forge-textDim border-transparent hover:text-forge-text'
              )}
            >
              {cat}
            </button>
          ))}
        </div>
      </div>

      {/* Grid of Task Templates */}
      <div className="p-6 grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
        {filtered.map((tpl) => {
          const runnable = SUPPORTED_TEMPLATE_IDS.has(tpl.id);
          return (
          <div
            key={tpl.id}
            className="rounded-lg bg-forge-surface border border-forge-border hover:border-forge-borderHighlight p-4 flex flex-col justify-between transition-colors shadow-md"
          >
            <div>
              <div className="flex items-start justify-between gap-2">
                <div className="flex items-center gap-2">
                  <div className="p-1.5 rounded bg-forge-panel border border-forge-border text-forge-accent">
                    <Terminal className="w-4 h-4" />
                  </div>
                  <div>
                    <h3 className="text-xs font-semibold text-forge-text font-sans">{tpl.name}</h3>
                    <div className="font-mono text-[10px] text-forge-textDim capitalize">
                      {tpl.type} • {tpl.category}
                    </div>
                  </div>
                </div>
                <span className="font-mono text-[10px] text-forge-textDim px-1.5 py-0.5 rounded bg-forge-bg border border-forge-border">
                  {tpl.id}
                </span>
              </div>

              <p className="text-xs text-forge-textMuted mt-2.5 leading-relaxed font-sans">
                {tpl.description}
              </p>
              <div className={`mt-2 text-[10px] font-mono ${runnable ? 'text-emerald-300' : 'text-amber-300'}`}>{runnable ? `Implemented handler: ${tpl.type}` : 'Planned / unavailable: no runtime handler'}</div>

              {/* Sample Code Snippet Box */}
              <div className="mt-3 relative group">
                <div className="flex items-center justify-between px-2.5 py-1 bg-forge-panel rounded-t border border-forge-borderSubtle text-[10px] font-mono text-forge-textDim">
                  <span className="flex items-center gap-1">
                    <Code className="w-3 h-3 text-forge-textDim" />
                    <span>Configuration note (examples are not executed)</span>
                  </span>
                  <button
                    onClick={() => handleCopyCode(tpl.id, tpl.sampleCodeSnippet)}
                    type="button"
                    title="Copy configuration note"
                    className="hover:text-forge-text transition-colors flex items-center gap-1"
                  >
                    {copiedId === tpl.id ? (
                      <>
                        <Check className="w-3 h-3 text-emerald-400" />
                        <span className="text-emerald-400">Copied</span>
                      </>
                    ) : (
                      <>
                        <Copy className="w-3 h-3" />
                        <span>Copy</span>
                      </>
                    )}
                  </button>
                </div>
                <pre className="p-2.5 bg-forge-bg rounded-b border-x border-b border-forge-borderSubtle text-[10.5px] font-mono text-forge-textMuted overflow-x-auto leading-relaxed select-text">
                  <code>{tpl.sampleCodeSnippet}</code>
                </pre>
              </div>

            </div>

            <div className="mt-4 pt-3 border-t border-forge-border flex items-center justify-end">
              <button
                onClick={() => onUseTemplateInWorkflow(tpl)}
                type="button"
                disabled={!runnable}
                className="px-3 py-1.5 rounded bg-forge-surface hover:bg-forge-surfaceHover border border-forge-border text-xs text-forge-text font-medium hover:border-forge-accent transition-colors disabled:opacity-50 disabled:cursor-not-allowed"
              >
                Insert into Active Graph →
              </button>
            </div>
          </div>
          );
        })}
      </div>
    </div>
  );
};
