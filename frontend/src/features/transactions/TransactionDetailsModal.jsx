import {
  formatCurrency,
  formatDateTime,
  formatTransactionStatus,
  formatTransactionType,
  formatCountryCode,
  getRiskLevel,
  formatRiskLabel,
  formatSignalLabel,
  getSignalDescription,
  parseTriggeredSignals,
} from '../../utils/formatters';
import Button from '../../components/common/Button';
import { useEffect } from 'react';

const normalizeReviewStatus = (value) => String(value || '').trim().toUpperCase().replace(/[\s-]+/g, '_');

const RISK_BAR_STYLES = {
  low: { bg: 'bg-emerald-500', track: 'bg-emerald-500/20', text: 'text-emerald-400' },
  medium: { bg: 'bg-amber-500', track: 'bg-amber-500/20', text: 'text-amber-400' },
  high: { bg: 'bg-red-500', track: 'bg-red-500/20', text: 'text-red-400' },
};

function FraudAssessment({
  riskScore,
  triggeredSignals,
  country,
  aiExplanation,
  aiExplanationGeneratedAt,
  showTitle = true,
}) {
  const level = getRiskLevel(riskScore);
  const label = formatRiskLabel(riskScore);
  const signals = parseTriggeredSignals(triggeredSignals);
  const barStyle = RISK_BAR_STYLES[level];
  const scoreValue = Number(riskScore) || 0;
  const widthPercent = Math.min(100, scoreValue);
  const explanation = String(aiExplanation || '').trim();
  const generatedLabel = aiExplanationGeneratedAt ? formatDateTime(aiExplanationGeneratedAt) : null;

  return (
    <div className="mt-5 rounded-2xl border border-crm-border bg-crm-bg/55 p-5 shadow-[0_18px_40px_rgba(2,8,23,0.35)]">
      {showTitle ? <h4 className="text-sm font-semibold text-crm-text">Fraud Assessment</h4> : null}

      <div className={`${showTitle ? 'mt-3' : 'mt-0'} flex items-center gap-4`}>
        <div className="flex-1">
          <div className="flex items-center justify-between text-xs">
            <span className="text-crm-textMuted">Risk Score</span>
            <span className={`font-semibold ${barStyle.text}`}>{scoreValue} / 99 &middot; {label}</span>
          </div>
          <div className={`mt-1.5 h-2 w-full overflow-hidden rounded-full ${barStyle.track}`}>
            <div
              className={`h-full rounded-full transition-all ${barStyle.bg}`}
              style={{ width: `${widthPercent}%` }}
            />
          </div>
        </div>
      </div>

      {country ? (
        <div className="mt-3 text-xs">
          <span className="text-crm-textMuted">Origin Country: </span>
          <span className="font-medium text-crm-text">{formatCountryCode(country)}</span>
        </div>
      ) : null}

      {signals.length > 0 ? (
        <div className="mt-3 space-y-2">
          <p className="text-xs font-medium text-crm-textMuted">Triggered Signals</p>
          <div className="space-y-2">
            {signals.map((signal) => (
              <div key={signal} className="flex items-start gap-3 px-1">
                <span className="mt-0.5 flex h-4 w-4 shrink-0 items-center justify-center rounded bg-red-500/20 text-[9px] font-bold text-red-400">
                  !
                </span>
                <div>
                  <p className="text-xs font-semibold text-crm-text">{formatSignalLabel(signal)}</p>
                  <p className="text-[11px] leading-relaxed text-crm-textMuted">{getSignalDescription(signal)}</p>
                </div>
              </div>
            ))}
          </div>
        </div>
      ) : (
        <p className="mt-3 text-xs text-crm-textMuted">No anomaly signals detected.</p>
      )}

      <div className="mt-4 border-t border-crm-border/70 pt-4">
        <h5 className="text-xs font-semibold text-crm-text">Scrooge AI Analysis</h5>

        {explanation ? (
          <p className="mt-2 text-xs leading-relaxed text-crm-text">{explanation}</p>
        ) : (
          <p className="mt-2 text-xs text-crm-textMuted">No AI explanation generated yet.</p>
        )}

        {generatedLabel ? (
          <p className="mt-2 text-[10px] text-crm-textMuted">Generated {generatedLabel}</p>
        ) : null}
      </div>
    </div>
  );
}

function TransactionDetailsModal({
  transaction,
  isOpen,
  onClose,
  variant = 'full',
  fraudActionsEnabled = false,
  onFraudResolve,
  fraudResolveBusyAction = null,
}) {
  if (!isOpen || !transaction) {
    return null;
  }

  const reviewStatus = normalizeReviewStatus(transaction.status);
  const showFraudActions = fraudActionsEnabled && reviewStatus === 'PENDING_REVIEW';

  useEffect(() => {
    const handleKeyDown = (event) => {
      if (event.key === 'Escape') {
        onClose?.();
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [onClose]);

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 px-4"
      role="dialog"
      aria-modal="true"
      aria-label="Transaction details"
      onClick={() => onClose?.()}
    >
      <div
        className="max-h-[90vh] w-full max-w-xl overflow-y-auto rounded-panel border border-crm-border bg-crm-surface p-5 shadow-panel"
        onClick={(event) => event.stopPropagation()}
      >
        <h3 className="text-lg font-semibold text-crm-text">
          {variant === 'fraud' ? 'Fraud Assessment' : 'Transaction Details'}
        </h3>

        {variant === 'fraud' ? null : (
          <dl className="mt-4 grid grid-cols-2 gap-3 text-sm">
            <div>
              <dt className="text-crm-textMuted">Transaction ID</dt>
              <dd className="text-crm-text">{transaction.id}</dd>
            </div>
            <div>
              <dt className="text-crm-textMuted">Account ID</dt>
              <dd className="text-crm-text">{transaction.accountId || '-'}</dd>
            </div>
            <div>
              <dt className="text-crm-textMuted">Type</dt>
              <dd className="text-crm-text">{formatTransactionType(transaction.type)}</dd>
            </div>
            <div>
              <dt className="text-crm-textMuted">Status</dt>
              <dd className="text-crm-text">{formatTransactionStatus(transaction.status)}</dd>
            </div>
            <div>
              <dt className="text-crm-textMuted">Amount</dt>
              <dd className="text-crm-text">{formatCurrency(transaction.amount, transaction.currency)}</dd>
            </div>
            <div>
              <dt className="text-crm-textMuted">Timestamp</dt>
              <dd className="text-crm-text">{formatDateTime(transaction.timestamp)}</dd>
            </div>
            <div>
              <dt className="text-crm-textMuted">Country</dt>
              <dd className="text-crm-text">{formatCountryCode(transaction.country)}</dd>
            </div>
            <div>
              <dt className="text-crm-textMuted">Client ID</dt>
              <dd className="text-crm-text">{transaction.clientId || '-'}</dd>
            </div>
          </dl>
        )}

        <FraudAssessment
          riskScore={transaction.riskScore}
          triggeredSignals={transaction.triggeredSignals}
          country={transaction.country}
          aiExplanation={transaction.aiExplanation}
          aiExplanationGeneratedAt={transaction.aiExplanationGeneratedAt}
          showTitle={variant !== 'fraud'}
        />

        {showFraudActions ? (
          <div className="mt-6 rounded-2xl border border-crm-border bg-crm-bg/40 p-4">
            <p className="text-xs font-semibold uppercase tracking-[0.12em] text-crm-textMuted">Fraud review</p>
            <p className="mt-2 text-sm text-crm-text">
              <span className="font-mono text-crm-textMuted">{transaction.transactionId || transaction.id}</span>
              <span className="mx-2 text-crm-textMuted">·</span>
              {formatTransactionType(transaction.type)}
              <span className="mx-2 text-crm-textMuted">·</span>
              {formatCurrency(transaction.amount, transaction.currency)}
            </p>
            <p className="mt-3 text-xs leading-relaxed text-crm-textMuted">
              Approve clears the fraud flag. Block rejects the payment. Notify client sends a fraud alert email (best-effort
              delivery) and returns the transaction to pending for normal processing.
            </p>
            <div
              className="mt-4 flex flex-wrap items-stretch gap-2"
              role="group"
              aria-label="Fraud review actions"
            >
              <Button
                size="sm"
                className="min-w-[7rem] flex-1 sm:flex-none"
                loading={fraudResolveBusyAction === 'APPROVE'}
                disabled={Boolean(fraudResolveBusyAction)}
                onClick={() => onFraudResolve?.('APPROVE')}
              >
                Approve
              </Button>
              <Button
                variant="secondary"
                size="sm"
                className="min-w-[7rem] flex-1 sm:flex-none"
                loading={fraudResolveBusyAction === 'EMAIL_NOTIFY'}
                disabled={Boolean(fraudResolveBusyAction)}
                onClick={() => onFraudResolve?.('EMAIL_NOTIFY')}
                title="Email a fraud alert to the client and return this transaction to pending"
              >
                Notify client
              </Button>
              <Button
                variant="danger"
                size="sm"
                className="min-w-[7rem] flex-1 sm:flex-none"
                loading={fraudResolveBusyAction === 'BLOCK'}
                disabled={Boolean(fraudResolveBusyAction)}
                onClick={() => onFraudResolve?.('BLOCK')}
              >
                Block
              </Button>
            </div>
          </div>
        ) : null}

        <div className="mt-6 flex justify-end">
          <Button variant="secondary" onClick={onClose}>
            Close
          </Button>
        </div>
      </div>
    </div>
  );
}

export default TransactionDetailsModal;
