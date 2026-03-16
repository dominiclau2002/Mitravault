import { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import Alert from '../components/feedback/Alert';
import Button from '../components/common/Button';
import ClientList from '../features/clients/ClientList';
import CreateClientModal from '../features/clients/CreateClientModal';
import useAuth from '../hooks/useAuth';
import { createClient, listClients } from '../services/clientService';

function AgentManageClientsPage() {
  const { user } = useAuth();
  const navigate = useNavigate();

  const [clients, setClients] = useState([]);
  const [loading, setLoading] = useState(true);
  const [actionLoading, setActionLoading] = useState(false);
  const [error, setError] = useState('');
  const [query, setQuery] = useState('');
  const [sortBy, setSortBy] = useState('createdAt');
  const [sortDirection, setSortDirection] = useState('desc');
  const [createOpen, setCreateOpen] = useState(false);
  const [openClientId, setOpenClientId] = useState('');

  const loadClients = useCallback(async () => {
    setLoading(true);
    setError('');

    try {
      const response = await listClients({
        viewer: user,
        search: query,
        sortBy,
        sortDirection,
      });

      setClients(response.items);
    } catch (loadError) {
      setError(loadError.message || 'Failed to load clients.');
    } finally {
      setLoading(false);
    }
  }, [user, query, sortBy, sortDirection]);

  useEffect(() => {
    loadClients();
  }, [loadClients]);

  const handleCreateClient = async (payload) => {
    setActionLoading(true);
    setError('');

    try {
      await createClient(payload, user);
      setCreateOpen(false);
      await loadClients();
    } catch (createError) {
      setError(createError.message || 'Failed to create client.');
    } finally {
      setActionLoading(false);
    }
  };

  return (
    <div className="space-y-4 p-4">
      <Alert tone="danger" message={error} />

      <section className="min-h-[calc(100vh-112px)] overflow-hidden rounded-panel border border-crm-border bg-crm-surface shadow-panel">
        <header className="border-b border-crm-border px-4 py-4 sm:px-5">
          <h1 className="text-3xl font-semibold text-crm-text">Client Management</h1>
        </header>

        <div className="space-y-6 p-4 sm:p-5">
          <div className="flex flex-wrap items-end gap-2">
            <Button
              variant="primary"
              className="h-10 px-5"
              onClick={() => setCreateOpen(true)}
            >
              Create New Client
            </Button>
            <input
              id="open-client-id"
              type="text"
              value={openClientId}
              onChange={(event) => setOpenClientId(event.target.value)}
              placeholder="Client ID"
              className="h-10 min-w-[180px] rounded-md border border-crm-border bg-crm-surface px-3 text-sm text-crm-text placeholder:text-crm-textMuted/80 focus:border-crm-primary focus:outline-none focus:ring-2 focus:ring-crm-primary/50"
              aria-label="Client ID to open"
            />
            <Button
              variant="secondary"
              className="h-10 px-5"
              onClick={() => {
                const trimmedClientId = openClientId.trim();
                if (!trimmedClientId) {
                  return;
                }

                navigate(`/clients/${trimmedClientId}`);
                setOpenClientId('');
              }}
            >
              Open by Client ID
            </Button>
          </div>

          <CreateClientModal
            isOpen={createOpen}
            onClose={() => setCreateOpen(false)}
            onSubmit={handleCreateClient}
            loading={actionLoading}
          />

          <ClientList
            clients={clients}
            loading={loading}
            query={query}
            sortBy={sortBy}
            sortDirection={sortDirection}
            onQueryChange={setQuery}
            onSortByChange={setSortBy}
            onSortDirectionChange={setSortDirection}
            onOpenClient={(clientId) => navigate(`/clients/${clientId}`)}
            onCreateClient={() => setCreateOpen(true)}
          />
        </div>
      </section>
    </div>
  );
}

export default AgentManageClientsPage;
