import { useEffect, useMemo, useRef, useState } from 'react';
import Button from '../../components/common/Button';
import Select from '../../components/common/Select';
import EmptyState from '../../components/feedback/EmptyState';
import SkeletonRows from '../../components/feedback/SkeletonRows';
import { formatPhone } from '../../utils/formatters';

const DEFAULT_ROWS_PER_PAGE = 10;
const ROWS_PER_PAGE_OPTIONS = [
  { value: 10, label: '10' },
  { value: 20, label: '20' },
  { value: 50, label: '50' },
];
const ACTION_OFFSET = 12;
const ACTION_BUTTON_WIDTH = 160;
const ACTION_BUTTON_HEIGHT = 36;
const ACTION_VIEWPORT_MARGIN = 12;

const splitName = (fullName = '') => {
  const parts = fullName.trim().split(/\s+/).filter(Boolean);
  return {
    firstName: parts[0] || '-',
    lastName: parts.length > 1 ? parts.slice(1).join(' ') : '-',
  };
};

const getStatusLabel = (status = '') => {
  const normalized = String(status).toLowerCase();

  if (normalized === 'verified') {
    return 'Verified';
  }

  if (normalized === 'rejected') {
    return 'Rejected';
  }

  if (normalized === 'pending') {
    return 'Pending';
  }

  return 'Unknown';
};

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
      <path
        d="M3 4.5L6 1.5L9 4.5"
        className={upStrokeClass}
        strokeWidth="1.5"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
      <path
        d="M3 7.5L6 10.5L9 7.5"
        className={downStrokeClass}
        strokeWidth="1.5"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function ViewIcon() {
  return (
    <svg 
      xmlns="http://www.w3.org/2000/svg" 
      fill="none" 
      viewBox="0 0 24 24" 
      strokeWidth={1.7} 
      stroke="currentColor" 
      className="h-4 w-4"
    >
      <path strokeLinecap="round" strokeLinejoin="round" d="M10.5 6h9.75M10.5 6a1.5 1.5 0 1 1-3 0m3 0a1.5 1.5 0 1 0-3 0M3.75 6H7.5m3 12h9.75m-9.75 0a1.5 1.5 0 0 1-3 0m3 0a1.5 1.5 0 0 0-3 0m-3.75 0H7.5m9-6h3.75m-3.75 0a1.5 1.5 0 0 1-3 0m3 0a1.5 1.5 0 0 0-3 0m-9.75 0h9.75" />
    </svg>
  );
}

function ChevronIcon({ direction = 'left', double = false }) {
  const leftPath = 'M9.5 3.25L5.5 7.25L9.5 11.25';
  const rightPath = 'M6.5 3.25L10.5 7.25L6.5 11.25';

  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 16 16"
      className="h-4 w-4 stroke-current"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
    >
      {double ? (
        <>
          <path d={direction === 'left' ? '11 3.25L7 7.25L11 11.25' : '5 3.25L9 7.25L5 11.25'} strokeWidth="1.4" strokeLinecap="round" strokeLinejoin="round" />
          <path d={direction === 'left' ? '7.5 3.25L3.5 7.25L7.5 11.25' : '8.5 3.25L12.5 7.25L8.5 11.25'} strokeWidth="1.4" strokeLinecap="round" strokeLinejoin="round" />
        </>
      ) : (
        <path d={direction === 'left' ? leftPath : rightPath} strokeWidth="1.4" strokeLinecap="round" strokeLinejoin="round" />
      )}
    </svg>
  );
}

function ClientList({
  clients,
  loading,
  sortBy,
  sortDirection,
  onSortByChange,
  onSortDirectionChange,
  onOpenClient,
  onCreateClient,
}) {
  const [searchInput, setSearchInput] = useState('');
  const [rowsPerPage, setRowsPerPage] = useState(DEFAULT_ROWS_PER_PAGE);
  const [page, setPage] = useState(1);
  const [rowAction, setRowAction] = useState(null);
  const actionButtonRef = useRef(null);

  const filteredClients = useMemo(() => {
    const normalizedSearch = searchInput.trim().toLowerCase();

    if (!normalizedSearch) {
      return clients;
    }

    return clients.filter((client) => {
      const normalizedName = String(client.fullName || '').trim().toLowerCase();
      if (!normalizedName) {
        return false;
      }

      if (normalizedName.startsWith(normalizedSearch)) {
        return true;
      }

      return normalizedName
        .split(/\s+/)
        .filter(Boolean)
        .some((part) => part.startsWith(normalizedSearch));
    });
  }, [clients, searchInput]);

  useEffect(() => {
    setPage(1);
  }, [searchInput, filteredClients.length, rowsPerPage]);

  useEffect(() => {
    if (!rowAction?.clientId) {
      return;
    }

    const hasSelectedClient = filteredClients.some((client) => String(client.id) === String(rowAction.clientId));
    if (!hasSelectedClient) {
      setRowAction(null);
    }
  }, [rowAction, filteredClients]);

  const totalPages = useMemo(
    () => Math.max(1, Math.ceil(filteredClients.length / rowsPerPage)),
    [filteredClients.length, rowsPerPage]
  );

  const currentPage = Math.min(page, totalPages);
  const startIndex = (currentPage - 1) * rowsPerPage;
  const visibleClients = filteredClients.slice(startIndex, startIndex + rowsPerPage);

  const handleSort = (field) => {
    if (sortBy === field) {
      onSortDirectionChange(sortDirection === 'asc' ? 'desc' : 'asc');
      return;
    }

    onSortByChange(field);
    onSortDirectionChange('asc');
  };

  const canGoPrev = currentPage > 1;
  const canGoNext = currentPage < totalPages;

  const getActionPosition = (clientX, clientY) => {
    const viewportWidth = window.innerWidth || 0;
    const viewportHeight = window.innerHeight || 0;
    const maxX = Math.max(ACTION_VIEWPORT_MARGIN, viewportWidth - ACTION_BUTTON_WIDTH - ACTION_VIEWPORT_MARGIN);
    const maxY = Math.max(ACTION_VIEWPORT_MARGIN, viewportHeight - ACTION_BUTTON_HEIGHT - ACTION_VIEWPORT_MARGIN);

    return {
      x: Math.min(Math.max(clientX + ACTION_OFFSET, ACTION_VIEWPORT_MARGIN), maxX),
      y: Math.min(Math.max(clientY + ACTION_OFFSET, ACTION_VIEWPORT_MARGIN), maxY),
    };
  };

  const showRowAction = (clientId, x, y) => {
    const position = getActionPosition(x, y);
    setRowAction({
      clientId,
      x: position.x,
      y: position.y,
    });
  };

  const handleRowClick = (event, clientId) => {
    showRowAction(clientId, event.clientX, event.clientY);
  };

  const handleRowKeyDown = (event, clientId) => {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      const bounds = event.currentTarget.getBoundingClientRect();
      showRowAction(clientId, bounds.right - 8, bounds.top + bounds.height / 2);
    }
  };

  useEffect(() => {
    if (!rowAction) {
      return undefined;
    }

    const dismissAction = () => setRowAction(null);
    const handlePointerDown = (event) => {
      if (actionButtonRef.current?.contains(event.target)) {
        return;
      }

      dismissAction();
    };
    const handleEscape = (event) => {
      if (event.key === 'Escape') {
        dismissAction();
      }
    };

    document.addEventListener('pointerdown', handlePointerDown);
    document.addEventListener('keydown', handleEscape);
    window.addEventListener('resize', dismissAction);
    window.addEventListener('scroll', dismissAction, true);

    return () => {
      document.removeEventListener('pointerdown', handlePointerDown);
      document.removeEventListener('keydown', handleEscape);
      window.removeEventListener('resize', dismissAction);
      window.removeEventListener('scroll', dismissAction, true);
    };
  }, [rowAction]);

  return (
    <div className="space-y-5">
      <div className="flex flex-col gap-3 xl:flex-row xl:items-center xl:justify-between">
        <div className="flex min-w-0 flex-1 flex-wrap items-center gap-2.5">
          <div className="relative w-full sm:w-[260px]">
            <div className="pointer-events-none absolute inset-y-0 left-0 flex items-center pl-3.5">
              <svg className="h-4 w-4 text-crm-textMuted" fill="none" viewBox="0 0 24 24" stroke="currentColor">
                <path strokeLinecap="round" strokeLinejoin="round" strokeWidth={2} d="M21 21l-6-6m2-5a7 7 0 11-14 0 7 7 0 0114 0z" />
              </svg>
            </div>
            <input
              id="client-search"
              value={searchInput}
              placeholder="Search clients..."
              onChange={(event) => setSearchInput(event.target.value)}
              aria-label="Search clients"
              className="h-10 w-full rounded-full border border-crm-border bg-crm-surface pl-10 pr-4 text-sm text-crm-text placeholder:text-crm-textMuted/80 transition-shadow focus:border-crm-primary focus:outline-none focus:ring-2 focus:ring-crm-primary/50"
            />
          </div>

          <Button
            variant="secondary"
            onClick={onCreateClient}
            className="h-10 shrink-0 rounded-full px-5"
          >
            Create New Client
          </Button>

        </div>

        <div className="flex justify-start xl:justify-end">
          <button
            type="button"
            className="inline-flex h-10 items-center gap-2 rounded-md border border-crm-border bg-crm-surface px-4 text-sm font-semibold text-crm-text transition-colors hover:bg-crm-surfaceAlt"
            aria-label="View options"
          >
            <ViewIcon />
            <span>View</span>
          </button>
        </div>
      </div>

      {loading ? <SkeletonRows rows={6} columns={6} /> : null}

      {!loading && filteredClients.length > 0 ? (
        <>
          <div className="overflow-hidden rounded-panel border border-crm-border bg-transparent">
            <div className="overflow-x-auto">
              <table className="min-w-[980px] w-full text-sm">
                <thead className="border-b border-crm-border">
                  <tr>
                    <th
                      className="w-[32%] px-4 py-4 text-left text-sm font-semibold text-crm-text"
                      aria-sort={sortBy === 'id' ? (sortDirection === 'asc' ? 'ascending' : 'descending') : 'none'}
                    >
                      <button
                        type="button"
                        className="inline-flex items-center gap-2 text-left transition-colors hover:text-crm-primary"
                        onClick={() => handleSort('id')}
                      >
                        Client ID
                        <SortIcon active={sortBy === 'id'} direction={sortDirection} />
                      </button>
                    </th>
                    <th
                      className="w-[12%] px-4 py-4 text-left text-sm font-semibold text-crm-text"
                      aria-sort={sortBy === 'fullName' ? (sortDirection === 'asc' ? 'ascending' : 'descending') : 'none'}
                    >
                      <button
                        type="button"
                        className="inline-flex items-center gap-2 text-left transition-colors hover:text-crm-primary"
                        onClick={() => handleSort('fullName')}
                      >
                        First Name
                        <SortIcon active={sortBy === 'fullName'} direction={sortDirection} />
                      </button>
                    </th>
                    <th className="w-[12%] px-4 py-4 text-left text-sm font-semibold text-crm-text">Last Name</th>
                    <th className="w-[20%] px-4 py-4 text-left text-sm font-semibold text-crm-text">Email</th>
                    <th className="w-[12%] px-4 py-4 text-left text-sm font-semibold text-crm-text">Phone</th>
                    <th
                      className="w-[10%] px-4 py-4 text-left text-sm font-semibold text-crm-text"
                      aria-sort={
                        sortBy === 'verificationStatus' ? (sortDirection === 'asc' ? 'ascending' : 'descending') : 'none'
                      }
                    >
                      <button
                        type="button"
                        className="inline-flex items-center gap-2 text-left transition-colors hover:text-crm-primary"
                        onClick={() => handleSort('verificationStatus')}
                      >
                        Status
                        <SortIcon active={sortBy === 'verificationStatus'} direction={sortDirection} />
                      </button>
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-crm-border">
                  {visibleClients.map((client) => {
                    const nameParts = splitName(client.fullName);

                    return (
                      <tr
                        key={client.id}
                        className="cursor-pointer transition-colors hover:bg-crm-surfaceAlt/50"
                        onClick={(event) => handleRowClick(event, client.id)}
                        onKeyDown={(event) => handleRowKeyDown(event, client.id)}
                        tabIndex={0}
                      >
                        <td className="px-4 py-3.5 align-top text-crm-text">{client.id}</td>
                        <td className="px-4 py-3.5 align-top text-crm-text">{nameParts.firstName}</td>
                        <td className="px-4 py-3.5 align-top text-crm-text">{nameParts.lastName}</td>
                        <td className="px-4 py-3.5 align-top text-crm-text">{client.email}</td>
                        <td className="px-4 py-3.5 align-top text-crm-text">{formatPhone(client.phone)}</td>
                        <td className="px-4 py-3.5 align-top text-crm-text">
                          {getStatusLabel(client.verificationStatus)}
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </div>

          {rowAction ? (
            <div
              ref={actionButtonRef}
              className="fixed z-30"
              style={{
                left: `${rowAction.x}px`,
                top: `${rowAction.y}px`,
              }}
            >
              <Button
                type="button"
                variant="secondary"
                size="sm"
                className="rounded-md px-3 text-xs shadow-lg"
                onClick={(event) => {
                  event.stopPropagation();
                  onOpenClient(rowAction.clientId);
                  setRowAction(null);
                }}
              >
                View Client Details
              </Button>
            </div>
          ) : null}

          <div className="flex flex-col gap-3 pt-1 sm:flex-row sm:items-center sm:justify-end">
            <div className="flex items-center gap-2 text-sm text-crm-textMuted">
              <span>Rows per page</span>
              <Select
                id="client-rows-per-page"
                name="rowsPerPage"
                value={rowsPerPage}
                onChange={(event) => setRowsPerPage(Number(event.target.value))}
                options={ROWS_PER_PAGE_OPTIONS}
                aria-label="Rows per page"
                containerClassName="w-[90px] min-w-[90px] space-y-0"
                className="h-9 rounded-xl bg-gradient-to-b from-crm-surface to-crm-surfaceAlt/60 px-3 py-1.5 text-sm font-semibold"
              />
            </div>

            <p className="text-sm text-crm-textMuted">
              Page {currentPage} of {totalPages}
            </p>

            {totalPages > 1 ? (
              <div className="flex items-center gap-1">
                <button
                  type="button"
                  onClick={() => setPage((prev) => Math.max(1, prev - 1))}
                  disabled={!canGoPrev}
                  className="inline-flex h-9 w-9 items-center justify-center rounded-md border border-crm-border bg-crm-surface text-crm-textMuted transition-colors hover:bg-crm-surfaceAlt hover:text-crm-text disabled:cursor-not-allowed disabled:opacity-40"
                  aria-label="Previous page"
                >
                  <ChevronIcon direction="left" />
                </button>
                <button
                  type="button"
                  onClick={() => setPage((prev) => Math.min(totalPages, prev + 1))}
                  disabled={!canGoNext}
                  className="inline-flex h-9 w-9 items-center justify-center rounded-md border border-crm-border bg-crm-surface text-crm-textMuted transition-colors hover:bg-crm-surfaceAlt hover:text-crm-text disabled:cursor-not-allowed disabled:opacity-40"
                  aria-label="Next page"
                >
                  <ChevronIcon direction="right" />
                </button>
              </div>
            ) : null}
          </div>
        </>
      ) : null}

      {!loading && filteredClients.length === 0 ? (
        <EmptyState
          title="No clients yet"
          message="Create your first client profile to begin account onboarding."
          actionLabel="Create Client"
          onAction={onCreateClient}
        />
      ) : null}
    </div>
  );
}

export default ClientList;
