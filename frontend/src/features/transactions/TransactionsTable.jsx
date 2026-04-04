import { useMemo, useState } from 'react';
import { createPortal } from 'react-dom';
import Table from '../../components/common/Table';
import SkeletonRows from '../../components/feedback/SkeletonRows';
import {
  formatCurrency,
  formatDate,
  formatTransactionStatus,
  formatTransactionType,
  formatCountryCode,
  getRiskLevel,
  formatRiskLabel,
  formatSignalLabel,
  parseTriggeredSignals,
  formatDateTime,
} from '../../utils/formatters';

const RISK_STYLES = {
  low: 'bg-emerald-500/15 text-crm-text ring-emerald-500/30',
  medium: 'bg-amber-500/15 text-crm-text ring-amber-500/30',
  high: 'bg-red-500/15 text-crm-text ring-red-500/30',
};

const normalizeTxnStatus = (value) => String(value || '').trim().toUpperCase().replace(/[\s-]+/g, '_');

function RiskBadge({ score }) {
  const level = getRiskLevel(score);
  const label = formatRiskLabel(score);
  const style = RISK_STYLES[level];

  return (
    <span className={`inline-flex items-center gap-1.5 rounded-full px-2 py-0.5 text-xs font-semibold ring-1 ring-inset ${style}`}>
      {label}
    </span>
  );
}

const clampText = (value, maxLength = 200) => {
  const normalized = String(value || '').trim();
  if (!normalized) return '';
  if (normalized.length <= maxLength) return normalized;
  return `${normalized.slice(0, maxLength).trim()}…`;
};

function AiTooltip({ anchorRect, title, body, footer }) {
  if (!anchorRect) return null;

  const TOOLTIP_WIDTH_PX = 320; // w-80
  const GAP = 10;
  const PADDING = 16;

  const preferredLeft = anchorRect.left;
  const maxLeft = window.innerWidth - TOOLTIP_WIDTH_PX - PADDING;
  const left = Math.min(Math.max(PADDING, preferredLeft), Math.max(PADDING, maxLeft));

  const preferredTop = anchorRect.bottom + GAP;
  const maxTop = window.innerHeight - PADDING;
  const top = Math.min(Math.max(PADDING, preferredTop), Math.max(PADDING, maxTop));

  return createPortal(
    <div
      className="fixed z-[9999] w-80 max-w-[min(60vw,22rem)] rounded-xl border border-crm-primary/35 bg-crm-bg/95 px-3.5 py-2.5 text-xs leading-relaxed text-crm-text shadow-[0_14px_32px_rgba(2,8,23,0.55)] backdrop-blur-sm"
      style={{ left, top }}
      role="tooltip"
    >
      <div
        className="absolute -top-1.5 left-3 h-3 w-3 rotate-45 border-l border-t border-crm-primary/35 bg-crm-bg/95"
        aria-hidden="true"
      />
      <p className="text-xs font-semibold text-crm-text">{title}</p>
      <p className="mt-1 text-xs text-crm-text">{body}</p>
      {footer ? <p className="mt-1.5 text-[10px] text-crm-textMuted">{footer}</p> : null}
      <p className="mt-1.5 text-[10px] font-semibold text-crm-textMuted">Click to open full details</p>
    </div>,
    document.body
  );
}

function AiHintIcon({ className = '' }) {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 24 24"
      className={className}
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
    >
      <circle cx="12" cy="12" r="9" stroke="currentColor" strokeWidth="2" />
      <circle cx="12" cy="7.4" r="1.2" fill="currentColor" />
      <path
        d="M12 10.2v7.2"
        stroke="currentColor"
        strokeWidth="2"
        strokeLinecap="round"
      />
    </svg>
  );
}

function AiHint({ aiExplanation, aiExplanationGeneratedAt, onOpenDetails, row }) {
  const explanation = String(aiExplanation || '').trim();
  const hasAi = Boolean(explanation);
  const [tooltipRect, setTooltipRect] = useState(null);

  if (!hasAi) return null;

  const generatedLabel = aiExplanationGeneratedAt ? formatDateTime(aiExplanationGeneratedAt) : null;
  const tooltipBody = useMemo(() => clampText(explanation, 220), [explanation]);

  return (
    <span className="inline-flex items-center">
      <button
        type="button"
        onClick={() => onOpenDetails?.(row)}
        aria-label="View AI explanation"
        className="inline-flex h-6 w-6 items-center justify-center text-crm-text transition-colors hover:text-crm-text focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-crm-text/70 focus-visible:ring-offset-2 focus-visible:ring-offset-transparent"
        onMouseEnter={(event) => setTooltipRect(event.currentTarget.getBoundingClientRect())}
        onMouseLeave={() => setTooltipRect(null)}
        onFocus={(event) => setTooltipRect(event.currentTarget.getBoundingClientRect())}
        onBlur={() => setTooltipRect(null)}
      >
        <AiHintIcon className="h-4 w-4" />
      </button>
      {tooltipRect ? (
        <AiTooltip
          anchorRect={tooltipRect}
          title="AI Explanation"
          body={tooltipBody}
          footer={generatedLabel ? `Generated ${generatedLabel}` : null}
        />
      ) : null}
    </span>
  );
}

function RiskWithAi({ score, aiExplanation, aiExplanationGeneratedAt, onOpenDetails, row }) {
  const level = getRiskLevel(score);
  const label = formatRiskLabel(score);
  const style = RISK_STYLES[level];
  const needsFraudReview = normalizeTxnStatus(row?.status) === 'PENDING_REVIEW';

  return (
    <span className="inline-flex max-w-[14rem] flex-wrap items-center gap-1.5">
      <span
        className={`inline-flex items-center gap-1.5 rounded-full px-2 py-0.5 text-xs font-semibold ring-1 ring-inset ${style}`}
        {...(needsFraudReview
          ? {
              title:
                'Risk band from score. This row is still in fraud review — open details to Approve, notify client, or Block.',
            }
          : {})}
      >
        <span>{label}</span>
        <AiHint
          aiExplanation={aiExplanation}
          aiExplanationGeneratedAt={aiExplanationGeneratedAt}
          onOpenDetails={onOpenDetails}
          row={row}
        />
      </span>
      {needsFraudReview ? (
        <span
          className="text-[10px] font-semibold leading-tight text-red-400"
          title="Fraud review required — open details (AI icon) to Approve, notify client, or Block."
        >
          Needs review
        </span>
      ) : null}
    </span>
  );
}

function SignalChips({ signals }) {
  const parsed = parseTriggeredSignals(signals);
  const hasSignals = parsed.length > 0;
  if (!hasSignals) return <span className="text-crm-textMuted">-</span>;

  return (
    <div className="flex flex-wrap items-center gap-1">
      {parsed.map((signal) => (
        <span
          key={signal}
          title={signal}
          className="inline-block rounded bg-crm-surfaceAlt px-1.5 py-0.5 text-[10px] font-medium uppercase tracking-wide text-crm-textMuted"
        >
          {formatSignalLabel(signal)}
        </span>
      ))}
    </div>
  );
}

function SortIcon({ active, direction }) {
  const upStrokeClass = active && direction === 'asc' ? 'stroke-crm-primary' : 'stroke-crm-textMuted/70';
  const downStrokeClass = active && direction === 'desc' ? 'stroke-crm-primary' : 'stroke-crm-textMuted/70';

  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 12 12"
      className="h-3.5 w-3.5 fill-none"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
    >
      <path d="M3 4.5L6 1.5L9 4.5" className={upStrokeClass} strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
      <path d="M3 7.5L6 10.5L9 7.5" className={downStrokeClass} strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

function TransactionsTable({ transactions, loading, sortBy, sortDirection, onSortChange, onOpenDetails }) {
  const buildSortableHeader = (label, field) => (
    <button
      type="button"
      className="inline-flex items-center gap-2 text-left transition-colors hover:text-crm-primary"
      onClick={() => {
        if (sortBy === field) {
          onSortChange(field, sortDirection === 'asc' ? 'desc' : 'asc');
          return;
        }
        onSortChange(field, 'asc');
      }}
    >
      <span>{label}</span>
      <SortIcon active={sortBy === field} direction={sortDirection} />
    </button>
  );

  const columns = [
    {
      key: 'transactionId',
      header: 'Transaction ID',
      render: (row) => row.transactionId || row.id || '-',
    },
    { key: 'clientId', header: buildSortableHeader('Client ID', 'clientId'), render: (row) => row.clientId || '-' },
    { key: 'accountId', header: 'Account ID', render: (row) => row.accountId || '-' },
    {
      key: 'type',
      header: buildSortableHeader('Type', 'type'),
      render: (row) => formatTransactionType(row.type),
    },
    {
      key: 'amount',
      header: buildSortableHeader('Amount', 'amount'),
      render: (row) => formatCurrency(row.amount, row.currency),
    },
    {
      key: 'country',
      header: 'Country',
      render: (row) => formatCountryCode(row.country),
    },
    {
      key: 'date',
      header: buildSortableHeader('Date', 'date'),
      render: (row) => formatDate(row.date || row.timestamp),
    },
    {
      key: 'riskScore',
      header: buildSortableHeader('Risk', 'riskScore'),
      render: (row) => (
        <RiskWithAi
          score={row.riskScore}
          aiExplanation={row.aiExplanation}
          aiExplanationGeneratedAt={row.aiExplanationGeneratedAt}
          onOpenDetails={onOpenDetails}
          row={row}
        />
      ),
    },
    {
      key: 'triggeredSignals',
      header: 'Signals',
      render: (row) => <SignalChips signals={row.triggeredSignals} />,
    },
    {
      key: 'status',
      header: buildSortableHeader('Status', 'status'),
      render: (row) => formatTransactionStatus(row.status),
    },
  ];

  if (loading) {
    return <SkeletonRows rows={8} columns={10} />;
  }

  return <Table columns={columns} rows={transactions} emptyState="No transactions match the current filters." />;
}

export default TransactionsTable;
