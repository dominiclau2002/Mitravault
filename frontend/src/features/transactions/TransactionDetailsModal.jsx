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

const RISK_BAR_STYLES = {
  low: { bg: 'bg-emerald-500', track: 'bg-emerald-500/20', text: 'text-emerald-400' },
  medium: { bg: 'bg-amber-500', track: 'bg-amber-500/20', text: 'text-amber-400' },
  high: { bg: 'bg-red-500', track: 'bg-red-500/20', text: 'text-red-400' },
};

function AiExplanationBlock({ explanation, generatedAt }) {
  if (!explanation) {
    return (
      <div className="mt-4 rounded-lg border border-dashed border-crm-border bg-crm-bg/40 px-4 py-3">
        <p className="text-xs text-crm-textMuted">No AI explanation generated yet.</p>
      </div>
    );
  }

  const generatedLabel = generatedAt
    ? formatDateTime(generatedAt)
    : null;

  return (
    <div className="mt-4 rounded-lg border border-crm-primary/25 bg-crm-primary/5 px-4 py-3">
      <div className="flex items-center gap-2">
        <span className="flex h-5 w-5 shrink-0 items-center justify-center rounded-md bg-crm-primary/20 text-[10px] font-bold text-crm-primary">AI</span>
        <h5 className="text-xs font-semibold text-crm-text">AI Explanation</h5>
      </div>
      <p className="mt-2 text-xs leading-relaxed text-crm-text">{explanation}</p>
      {generatedLabel ? (
        <p className="mt-2 text-[10px] text-crm-textMuted">Generated {generatedLabel}</p>
      ) : null}
    </div>
  );
}

function FraudAssessment({ riskScore, triggeredSignals, country, aiExplanation, aiExplanationGeneratedAt }) {
  const level = getRiskLevel(riskScore);
  const label = formatRiskLabel(riskScore);
  const signals = parseTriggeredSignals(triggeredSignals);
  const barStyle = RISK_BAR_STYLES[level];
  const scoreValue = Number(riskScore) || 0;
  const widthPercent = Math.min(100, scoreValue);

  return (
    <div className="mt-5 rounded-lg border border-crm-border bg-crm-bg/60 p-4">
      <h4 className="text-sm font-semibold text-crm-text">Fraud Assessment</h4>

      <div className="mt-3 flex items-center gap-4">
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
          <div className="space-y-1.5">
            {signals.map((signal) => (
              <div key={signal} className="flex items-start gap-2 rounded-md bg-crm-surfaceAlt/60 px-2.5 py-1.5">
                <span className="mt-0.5 flex h-4 w-4 shrink-0 items-center justify-center rounded bg-red-500/20 text-[9px] font-bold text-red-400">!</span>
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

      <AiExplanationBlock explanation={aiExplanation} generatedAt={aiExplanationGeneratedAt} />
    </div>
  );
}

function TransactionDetailsModal({ transaction, isOpen, onClose }) {
  if (!isOpen || !transaction) {
    return null;
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/70 px-4"
      role="dialog"
      aria-modal="true"
      aria-label="Transaction details"
    >
      <div className="max-h-[90vh] w-full max-w-xl overflow-y-auto rounded-panel border border-crm-border bg-crm-surface p-5 shadow-panel">
        <h3 className="text-lg font-semibold text-crm-text">Transaction Details</h3>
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

        <FraudAssessment
          riskScore={transaction.riskScore}
          triggeredSignals={transaction.triggeredSignals}
          country={transaction.country}
          aiExplanation={transaction.aiExplanation}
          aiExplanationGeneratedAt={transaction.aiExplanationGeneratedAt}
        />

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
