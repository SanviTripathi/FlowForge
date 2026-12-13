import React from 'react';
import { Activity, GitBranch, Play, BookOpen, Settings, Layers, LayoutDashboard } from 'lucide-react';
import { cn } from '../../utils/formatters';
import { TASK_CATALOG } from '../../data/taskCatalog';

export type NavTab = 'dashboard' | 'workflows' | 'runs' | 'catalog' | 'settings';

interface SidebarProps {
  currentTab: NavTab;
  onTabChange: (tab: NavTab) => void;
  selectedWorkspace: string;
  workflowCount: number;
  runCount: number;
  backendConnected: boolean | null;
}

export const Sidebar: React.FC<SidebarProps> = ({
  currentTab,
  onTabChange,
  selectedWorkspace,
  workflowCount,
  runCount,
  backendConnected,
}) => {

  const navItems = [
    { id: 'dashboard' as NavTab, label: 'Overview', icon: LayoutDashboard },
    {
      id: 'workflows' as NavTab,
      label: 'Workflows',
      icon: GitBranch,
      count: workflowCount,
    },
    {
      id: 'runs' as NavTab,
      label: 'Run history',
      icon: Play,
      count: runCount,
    },
    {
      id: 'catalog' as NavTab,
      label: 'Task Catalog',
      icon: BookOpen,
      count: TASK_CATALOG.length,
    },
    {
      id: 'settings' as NavTab,
      label: 'Settings',
      icon: Settings,
    },
  ];

  return (
    <aside className="flex h-screen w-60 shrink-0 flex-col border-r border-forge-border bg-forge-surface select-none max-md:w-16">
      {/* Brand & Wordmark */}
      <div className="flex h-16 items-center justify-between border-b border-forge-border px-4 max-md:justify-center max-md:px-2">
        <div className="flex items-center gap-2.5">
          <div className="flex h-8 w-8 items-center justify-center rounded-lg border border-forge-borderHighlight bg-forge-accentSoft text-forge-accent">
            <Layers className="h-4 w-4" />
          </div>
          <div className="flex flex-col max-md:hidden">
            <span className="font-sans text-sm font-semibold tracking-tight text-forge-text">
              FlowForge
            </span>
            <span className="mt-0.5 text-[10px] font-mono leading-none text-forge-textDim">
              LOCAL ORCHESTRATOR
            </span>
          </div>
        </div>
      </div>

      {/* Workspace Selector */}
      <div className="border-b border-forge-borderSubtle p-3 max-md:hidden">
        <div title="One local workspace and data store" className="w-full rounded-lg border border-forge-border bg-forge-bg px-2.5 py-2 text-xs text-forge-text">
          <div className="flex items-center gap-2 truncate">
            <span className={`h-1.5 w-1.5 rounded-full ${backendConnected ? 'bg-forge-success' : backendConnected === false ? 'bg-forge-danger' : 'bg-forge-warning'}`}></span>
            <span className="truncate font-mono text-[11px] text-forge-text">{selectedWorkspace}</span>
          </div>
          <span className="mt-1 block pl-3.5 font-mono text-[9px] text-forge-textDim">Single local data store</span>
        </div>
      </div>

      {/* Primary Navigation */}
      <nav aria-label="Main navigation" className="flex-1 space-y-1 px-2 py-4">
        <div className="px-2 pb-2 pt-1 font-mono text-[9px] font-semibold uppercase tracking-[0.16em] text-forge-textDim max-md:hidden">Workspace</div>
        {navItems.map((item) => {
          const Icon = item.icon;
          const isActive = currentTab === item.id;
          return (
            <button
              key={item.id}
              onClick={() => onTabChange(item.id)}
              aria-current={isActive ? 'page' : undefined}
              title={item.label}
              className={cn(
                'relative flex w-full items-center justify-between rounded-lg border px-2.5 py-2.5 text-left text-xs transition-colors focus-visible:outline-none max-md:justify-center max-md:px-0',
                isActive
                  ? 'border-forge-border bg-forge-accentSoft text-forge-text font-medium'
                  : 'border-transparent text-forge-textMuted hover:border-forge-borderSubtle hover:bg-forge-surfaceHover/60 hover:text-forge-text'
              )}
            >
              <div className="flex items-center gap-3">
                <Icon className={cn('h-4 w-4', isActive ? 'text-forge-accent' : 'text-forge-textDim')} />
                <span className="max-md:hidden">{item.label}</span>
              </div>
              {item.count !== undefined && (
                <span
                  className={cn(
                    'rounded border px-1.5 py-0.5 font-mono text-[10px] max-md:hidden',
                    isActive
                      ? 'bg-forge-bg text-forge-text border-forge-border'
                      : 'text-forge-textDim border-transparent'
                  )}
                >
                  {item.count}
                </span>
              )}
            </button>
          );
        })}
      </nav>

      {/* Engine Status Footer */}
      <div className="border-t border-forge-border bg-forge-bg/50 p-3 max-md:hidden">
        <div className="flex items-center justify-between font-mono text-[11px] text-forge-textDim">
          <div className="flex items-center gap-1.5">
            <span className={cn('h-1.5 w-1.5 rounded-full', backendConnected === null ? 'bg-forge-warning' : backendConnected ? 'bg-forge-success' : 'bg-forge-danger')}></span>
            <Activity className="h-3.5 w-3.5" />
            <span>Engine status</span>
          </div>
          <span className={cn('text-[10px]', backendConnected === false ? 'text-rose-300' : 'text-forge-textMuted')}>{backendConnected === null ? 'Checking' : backendConnected ? 'Connected' : 'Offline'}</span>
        </div>
        <div className="mt-1 truncate pl-5 font-mono text-[10px] text-forge-textDim">{backendConnected === true ? 'Connected · Local API' : backendConnected === false ? 'API unavailable' : 'Checking local API'}</div>
      </div>
    </aside>
  );
};
