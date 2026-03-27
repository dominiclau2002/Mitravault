import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import PageShell from '../components/layout/PageShell';
import Card from '../components/common/Card';
import Button from '../components/common/Button';
import Table from '../components/common/Table';
import Alert from '../components/feedback/Alert';
import Spinner from '../components/feedback/Spinner';
import AccountSummaryCard from '../features/accounts/AccountSummaryCard';
import useAuth from '../hooks/useAuth';
import { ROLES } from '../config/roles';
import { getAccountById } from '../services/accountService';
import { getClientById } from '../services/clientService';
import { getRecentTransactions } from '../services/transactionService';
import { formatCurrency, formatDateTime, formatTransactionType } from '../utils/formatters';

function AccountDetailsPage() {
  const { accountId } = useParams();
  const navigate = useNavigate();
  const { user } = useAuth();

  const [account, setAccount] = useState(null);
  const [client, setClient] = useState(null);
  const [transactions, setTransactions] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const loadPage = useCallback(async () => {
    setLoading(true);
    setError('');

    try {
      const accountData = await getAccountById(accountId, user);
      const [clientData, txData] = await Promise.all([
        getClientById(accountData.clientId, user),
        getRecentTransactions({ accountId: accountData.id, limit: 6, viewer: user }),
      ]);

      setAccount(accountData);
      setClient(clientData);
      setTransactions(txData.items);
    } catch (loadError) {
      setError(loadError.message || 'Failed to load account details.');
    } finally {
      setLoading(false);
    }
  }, [accountId, user]);

  useEffect(() => {
    loadPage();
  }, [loadPage]);

  if (loading) {
    return (
      <div className="flex min-h-[calc(100vh-56px)] items-center justify-center">
        <Spinner />
      </div>
    );
  }

  const columns = [
    {
      key: 'timestamp',
      header: 'Timestamp',
      render: (row) => formatDateTime(row.timestamp),
    },
    {
      key: 'type',
      header: 'Type',
      render: (row) => formatTransactionType(row.type),
    },
    {
      key: 'description',
      header: 'Description',
    },
    {
      key: 'amount',
      header: 'Amount',
      render: (row) => formatCurrency(row.amount, row.currency),
    },
  ];
  const transactionsPath = user?.role === ROLES.AGENT ? '/transactions' : '/admin/transactions';

  return (
    <PageShell
      title={account ? `Account ${account.id}` : 'Account Details'}
      subtitle={client ? `Client: ${client.fullName}` : 'Account overview and transaction preview'}
      actions={
        <Button variant="secondary" onClick={() => navigate(`/clients/${account?.clientId || ''}`)}>
          Back to Client
        </Button>
      }
    >
      <Alert tone="danger" message={error} />
      <AccountSummaryCard account={account} />

      <Card
        title="Recent Transactions"
        subtitle="Latest account movements"
        actions={
          <Link
            to={`${transactionsPath}?accountId=${account?.id || ''}`}
            className="rounded-md border border-crm-border bg-crm-surfaceAlt px-3 py-2 text-sm text-crm-text hover:bg-crm-surface"
          >
            Open Full Transactions
          </Link>
        }
      >
        <Table columns={columns} rows={transactions} emptyState="No recent transactions available." />
      </Card>
    </PageShell>
  );
}

export default AccountDetailsPage;
