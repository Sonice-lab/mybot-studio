import type { ReactNode } from 'react';

export function JobDetailStatusBadge({
  children,
  status,
  tone,
}: {
  children: ReactNode;
  status?: string;
  tone?: 'on' | 'off' | 'warn';
}) {
  const positive = tone === 'on' || ['AGREED', 'PAID', 'SUCCEEDED', 'REFUNDED', 'PARTIALLY_REFUNDED'].includes(status ?? '');
  const negative = tone === 'warn' || ['FAILED', 'EXPIRED', 'INVALIDATED', 'CANCELED'].includes(status ?? '');
  const className = positive ? 'o03-badge--positive' : negative ? 'o03-badge--negative' : '';
  return <span className={`o03-badge ${className}`}>{children}</span>;
}
