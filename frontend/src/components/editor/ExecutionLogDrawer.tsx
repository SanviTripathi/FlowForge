import React, { useState, useEffect, useRef } from 'react';
import { Terminal, X, Trash2, ArrowDown } from 'lucide-react';
import { LogEntry, LogLevel } from '../../types/run';
import { cn } from '../../utils/formatters';

interface ExecutionLogDrawerProps {
  logs: LogEntry[];
  isOpen: boolean;
  onClose: () => void;
  onClearLogs: () => void;
  isExecuting?: boolean;
}

export const ExecutionLogDrawer: React.FC<ExecutionLogDrawerProps> = ({
  logs,
  isOpen,
  onClose,
  onClearLogs,
  isExecuting = false,
}) => {
  const [selectedLevel, setSelectedLevel] = useState<string>('ALL');
  const [filterQuery, setFilterQuery] = useState('');
  const [autoScroll, setAutoScroll] = useState(true);
  const scrollRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (autoScroll && scrollRef.current) {
      scrollRef.current.scrollTop = scrollRef.current.scrollHeight;
    }
  }, [logs, autoScroll]);

  if (!isOpen) return null;

  const filteredLogs = logs.filter((log) => {
    if (selectedLevel !== 'ALL' && log.level !== selectedLevel) return false;
    if (filterQuery) {
      const q = filterQuery.toLowerCase();
      return (
        log.message.toLowerCase().includes(q) ||
        (log.taskId && log.taskId.toLowerCase().includes(q))
      );
    }
    return true;
  });

  const getLevelBadgeClass = (level: LogLevel) => {
    switch (level) {
      case 'ERROR':
        return 'text-rose-400 bg-rose-500/10 border-rose-500/30';
      case 'WARN':
        return 'text-amber-400 bg-amber-500/10 border-amber-500/30';
      case 'DEBUG':
        return 'text-purple-400 bg-purple-500/10 border-purple-500/30';
      case 'INFO':
      default:
        return 'text-sky-400 bg-sky-500/10 border-sky-500/30';
    }
  };

  return (
    <div className="h-64 border-t border-forge-border bg-forge-bg flex flex-col shrink-0 select-none z-20 shadow-2xl">
      {/* Drawer Header & Controls */}
      <div className="h-9 px-4 border-b border-forge-border bg-forge-surface flex items-center justify-between">
        <div className="flex items-center gap-3">
          <div className="flex items-center gap-2">
            <Terminal className="w-3.5 h-3.5 text-forge-textMuted" />
            <span className="text-xs font-semibold text-forge-text font-sans">
              Execution Console
            </span>
            {isExecuting && (
              <span className="flex items-center gap-1 font-mono text-[10px] text-sky-400 bg-sky-500/10 px-1.5 py-0.2 rounded border border-sky-500/30">
                <span className="w-1.5 h-1.5 rounded-full bg-sky-400 animate-pulse" />
                Live Engine Stream
              </span>
            )}
          </div>

          <span className="font-mono text-[11px] text-forge-textDim">
            {filteredLogs.length} entries
          </span>
        </div>

        {/* Filter Toolbar */}
        <div className="flex items-center gap-2">
          {/* Level Filter */}
          <div className="flex items-center gap-1 text-[11px] font-mono">
            {['ALL', 'INFO', 'WARN', 'ERROR'].map((lvl) => (
              <button
                key={lvl}
                onClick={() => setSelectedLevel(lvl)}
                className={cn(
                  'px-1.5 py-0.5 rounded text-[10px] border transition-colors',
                  selectedLevel === lvl
                    ? 'bg-forge-surfaceHover text-forge-text border-forge-borderHighlight'
                    : 'text-forge-textDim border-transparent hover:text-forge-text'
                )}
              >
                {lvl}
              </button>
            ))}
          </div>

          <div className="w-[1px] h-3.5 bg-forge-border mx-1" />

          {/* Search Query */}
          <div className="relative">
            <input
              type="text"
              placeholder="Filter logs..."
              value={filterQuery}
              onChange={(e) => setFilterQuery(e.target.value)}
              className="w-32 px-2 py-0.5 rounded bg-forge-bg border border-forge-border text-[11px] text-forge-text placeholder:text-forge-textDim outline-none font-mono"
            />
          </div>

          {/* Auto scroll toggle */}
          <button
            onClick={() => setAutoScroll(!autoScroll)}
            title="Auto-scroll to latest entry"
            className={cn(
              'p-1 rounded text-forge-textMuted hover:text-forge-text transition-colors',
              autoScroll ? 'text-forge-accent' : 'text-forge-textDim'
            )}
          >
            <ArrowDown className="w-3.5 h-3.5" />
          </button>

          {/* Clear Logs */}
          <button
            onClick={onClearLogs}
            title="Clear Console"
            className="p-1 rounded text-forge-textMuted hover:text-rose-400 transition-colors"
          >
            <Trash2 className="w-3.5 h-3.5" />
          </button>

          {/* Close */}
          <button
            onClick={onClose}
            className="p-1 rounded text-forge-textMuted hover:text-forge-text transition-colors"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
      </div>

      {/* Log Output Stream */}
      <div
        ref={scrollRef}
        className="flex-1 overflow-y-auto p-3 font-mono text-[11px] space-y-1 bg-forge-bg text-forge-text select-text"
      >
        {filteredLogs.length === 0 ? (
          <div className="text-forge-textDim py-8 text-center italic font-sans text-xs">
            No execution logs to display. Trigger "Run Workflow" to initiate execution stream.
          </div>
        ) : (
          filteredLogs.map((log) => (
            <div
              key={log.id}
              className="flex items-start gap-2.5 py-0.5 px-1 hover:bg-forge-surface/60 rounded font-mono leading-relaxed"
            >
              <span className="text-forge-textDim shrink-0">{log.timestamp}</span>
              <span
                className={cn(
                  'px-1 py-0.2 rounded border text-[9px] uppercase tracking-wider shrink-0 font-bold',
                  getLevelBadgeClass(log.level)
                )}
              >
                {log.level}
              </span>
              {log.taskId && (
                <span className="text-forge-textMuted shrink-0 font-semibold text-[10px]">
                  [{log.taskId}]
                </span>
              )}
              <span
                className={cn(
                  'break-all',
                  log.level === 'ERROR'
                    ? 'text-rose-300 font-semibold'
                    : log.level === 'WARN'
                    ? 'text-amber-300'
                    : 'text-forge-text'
                )}
              >
                {log.message}
              </span>
            </div>
          ))
        )}
      </div>
    </div>
  );
};
