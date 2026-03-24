import Card from '../../components/common/Card';
import Badge from '../../components/common/Badge';
import { formatCurrency, formatDate } from '../../utils/formatters';
import { formatEnumLabel } from './accountEnums';

function AccountSummaryCard({ account }) {
  if (!account) {
    return null;
  }

  return (
    <Card
      title={`Account ${account.id}`}
      subtitle="Current account details and financial posture"
      actions={
        <Badge
          label={formatEnumLabel(account.accountStatus || account.status)}
          variant={(account.accountStatus || account.status) === 'ACTIVE' ? 'success' : 'danger'}
        />
      }
    >
      <dl className="grid gap-4 md:grid-cols-3">
        <div>
          <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Type</dt>
          <dd className="mt-1 text-sm text-crm-text">{formatEnumLabel(account.accountType || account.type)}</dd>
        </div>
        <div>
          <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Currency</dt>
          <dd className="mt-1 text-sm text-crm-text">{account.currency}</dd>
        </div>
        <div>
          <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Opened</dt>
          <dd className="mt-1 text-sm text-crm-text">{formatDate(account.openingDate || account.openedAt)}</dd>
        </div>
        <div className="md:col-span-3">
          <dt className="text-xs uppercase tracking-wide text-crm-textMuted">Initial Deposit</dt>
          <dd className="mt-1 text-xl font-semibold text-crm-text">
            {formatCurrency(account.initialDeposit ?? account.balance, account.currency)}
          </dd>
        </div>
      </dl>
    </Card>
  );
}

export default AccountSummaryCard;
