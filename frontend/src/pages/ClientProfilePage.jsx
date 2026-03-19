import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import PageShell from '../components/layout/PageShell';
import Button from '../components/common/Button';
import Card from '../components/common/Card';
import Badge from '../components/common/Badge';
import Modal from '../components/common/Modal';
import Alert from '../components/feedback/Alert';
import Spinner from '../components/feedback/Spinner';
import ClientProfileView from '../features/clients/ClientProfileView';
import VerifyClientPanel from '../features/clients/VerifyClientPanel';
import DeleteClientConfirm from '../features/clients/DeleteClientConfirm';
import AccountList from '../features/accounts/AccountList';
import CreateAccountForm from '../features/accounts/CreateAccountForm';
import ActivityLogList from '../features/logs/ActivityLogList';
import useAuth from '../hooks/useAuth';
import {
  deleteClient,
  getClientActivity,
  getClientById,
  updateClient,
  verifyClient,
} from '../services/clientService';
import { createAccount, deleteAccount, listAccountsByClient } from '../services/accountService';
import { DASHBOARD_PATHS } from '../config/roles';
import { USE_REAL_CLIENT_API } from '../config/env';

const tabs = USE_REAL_CLIENT_API
  ? [{ key: 'profile', label: 'Profile' }]
  : [
      { key: 'profile', label: 'Profile' },
      { key: 'accounts', label: 'Accounts' },
      { key: 'logs', label: 'Activity Logs' },
    ];

function ClientProfilePage() {
  const { clientId } = useParams();
  const navigate = useNavigate();
  const { user, role } = useAuth();

  const [activeTab, setActiveTab] = useState('profile');
  const [client, setClient] = useState(null);
  const [accounts, setAccounts] = useState([]);
  const [logs, setLogs] = useState([]);
  const [loading, setLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(false);
  const [error, setError] = useState('');
  const [showDeleteClient, setShowDeleteClient] = useState(false);
  const [accountToDelete, setAccountToDelete] = useState(null);

  const loadPage = useCallback(async () => {
    setLoading(true);
    setError('');

    try {
      if (USE_REAL_CLIENT_API) {
        const clientData = await getClientById(clientId, user);
        setClient(clientData);
        setAccounts([]);
        setLogs([]);
        return;
      }

      const [clientData, accountsData, logData] = await Promise.all([
        getClientById(clientId, user),
        listAccountsByClient(clientId, user),
        getClientActivity(clientId, user),
      ]);

      setClient(clientData);
      setAccounts(accountsData.items);
      setLogs(logData);
    } catch (loadError) {
      setError(loadError.message || 'Failed to load client profile.');
    } finally {
      setLoading(false);
    }
  }, [clientId, user]);

  useEffect(() => {
    loadPage();
  }, [loadPage]);

  const runAction = async (handler) => {
    setActionLoading(true);
    setError('');

    try {
      const result = await handler();
      await loadPage();
      return result;
    } catch (actionError) {
      setError(actionError.message || 'Action failed.');
      throw actionError;
    } finally {
      setActionLoading(false);
    }
  };

  if (loading) {
    return (
      <div className="flex min-h-[calc(100vh-56px)] items-center justify-center">
        <Spinner />
      </div>
    );
  }

  if (!client) {
    return (
      <PageShell title="Client Profile" subtitle="Client record was not found.">
        <Alert tone="danger" message={error || 'Client not found.'} />
      </PageShell>
    );
  }

  return (
    <PageShell
      title={client.fullName}
      subtitle={`Client ID: ${client.id}`}
      actions={
        <div className="flex flex-wrap items-center gap-2">
          <Badge
            label={String(client.verificationStatus || '').toUpperCase() || 'PENDING'}
            variant={
              client.verificationStatus === 'verified'
                ? 'success'
                : client.verificationStatus === 'rejected'
                  ? 'danger'
                  : 'warning'
            }
          />
          <Button variant="danger" onClick={() => setShowDeleteClient(true)}>
            Delete Client
          </Button>
        </div>
      }
    >
      <Alert tone="danger" message={error} />

      <div className="flex flex-wrap gap-2 border-b border-crm-border pb-3">
        {tabs.map((tab) => (
          <button
            key={tab.key}
            type="button"
            className={`rounded-md px-3 py-2 text-sm font-medium transition-colors ${
              activeTab === tab.key
                ? 'bg-crm-primary text-white'
                : 'bg-crm-surfaceAlt text-crm-textMuted hover:text-crm-text'
            }`}
            onClick={() => setActiveTab(tab.key)}
          >
            {tab.label}
          </button>
        ))}
      </div>

      {activeTab === 'profile' ? (
        <div className="space-y-4">
          <ClientProfileView
            client={client}
            loading={actionLoading}
            onSave={(payload) => runAction(() => updateClient(client.id, payload, user))}
          />
          <VerifyClientPanel
            verificationStatus={client.verificationStatus}
            loading={actionLoading}
            onVerify={(payload) => runAction(() => verifyClient(client.id, payload, user))}
          />
        </div>
      ) : null}

      {!USE_REAL_CLIENT_API && activeTab === 'accounts' ? (
        <div className="space-y-4">
          <Card title="Create Account" subtitle="Open a new financial account for this client.">
            <CreateAccountForm
              loading={actionLoading}
              onSubmit={(payload) => runAction(() => createAccount({ ...payload, clientId: client.id }, user))}
            />
          </Card>

          <Card title="Accounts" subtitle="View and manage linked accounts.">
            <AccountList
              accounts={accounts}
              loading={loading}
              onOpenAccount={(accountId) => navigate(`/accounts/${accountId}`)}
              onDeleteAccount={(account) => setAccountToDelete(account)}
            />
          </Card>
        </div>
      ) : null}

      {!USE_REAL_CLIENT_API && activeTab === 'logs' ? (
        <Card title="Activity Logs" subtitle="Audit trail for profile and account actions.">
          <ActivityLogList logs={logs} />
        </Card>
      ) : null}

      <DeleteClientConfirm
        isOpen={showDeleteClient}
        clientName={client.fullName}
        loading={actionLoading}
        onClose={() => setShowDeleteClient(false)}
        onConfirm={async () => {
          await runAction(() => deleteClient(client.id, user));
          navigate(DASHBOARD_PATHS[role] || '/login');
        }}
      />

      {!USE_REAL_CLIENT_API ? (
        <Modal
          isOpen={Boolean(accountToDelete)}
          title="Delete Account"
          description={`Delete account ${accountToDelete?.id || ''}? All related transactions will be removed.`}
          confirmLabel="Delete"
          confirmVariant="danger"
          onCancel={() => setAccountToDelete(null)}
          onConfirm={async () => {
            await runAction(() => deleteAccount(accountToDelete.id, user));
            setAccountToDelete(null);
          }}
          isLoading={actionLoading}
        />
      ) : null}
    </PageShell>
  );
}

export default ClientProfilePage;
