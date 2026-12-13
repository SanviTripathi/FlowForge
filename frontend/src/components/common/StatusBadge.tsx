import React from 'react';
import { TaskStatus } from '../../types/workflow';
import { getStatusTheme, cn } from '../../utils/formatters';

interface StatusBadgeProps {
  status: TaskStatus;
  size?: 'sm' | 'md';
  showDot?: boolean;
  className?: string;
}

export const StatusBadge: React.FC<StatusBadgeProps> = ({
  status,
  size = 'md',
  showDot = true,
  className,
}) => {
  const theme = getStatusTheme(status);

  return (
    <span
      className={cn(
        'inline-flex items-center gap-1.5 font-mono uppercase tracking-wider rounded border select-none',
        theme.bg,
        theme.text,
        theme.border,
        size === 'sm' ? 'px-1.5 py-0.5 text-[10px]' : 'px-2 py-0.5 text-xs',
        className
      )}
    >
      {showDot && (
        <span
          className={cn(
            'rounded-full',
            theme.dot,
            size === 'sm' ? 'w-1.5 h-1.5' : 'w-2 h-2'
          )}
        />
      )}
      <span>{status}</span>
    </span>
  );
};
