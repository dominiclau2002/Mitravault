import { useEffect, useMemo, useState } from 'react';
import Button from '../../components/common/Button';
import EmptyState from '../../components/feedback/EmptyState';
import SkeletonRows from '../../components/feedback/SkeletonRows';

const DEFAULT_ROWS_PER_PAGE = 10;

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
    return 'VERIFIED';
  }

  if (normalized === 'rejected') {
    return 'REJECTED';
  }

  if (normalized === 'pending') {
    return 'PENDING';
  }

  return 'UNKNOWN';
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
      aria-hidden="true"
      viewBox="0 0 16 16"
      className="h-4 w-4 stroke-current"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
    >
      <line x1="3" y1="4" x2="13" y2="4" strokeWidth="1.4" strokeLinecap="round" />
      <line x1="3" y1="8" x2="13" y2="8" strokeWidth="1.4" strokeLinecap="round" />
      <line x1="3" y1="12" x2="13" y2="12" strokeWidth="1.4" strokeLinecap="round" />
      <circle cx="6" cy="4" r="1.2" strokeWidth="1.2" />
      <circle cx="10" cy="8" r="1.2" strokeWidth="1.2" />
      <circle cx="7" cy="12" r="1.2" strokeWidth="1.2" />
    </svg>
  );
}

function MoreIcon() {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 16 16"
      className="h-4 w-4 fill-current"
      xmlns="http://www.w3.org/2000/svg"
    >
      <circle cx="4" cy="8" r="1.25" />
      <circle cx="8" cy="8" r="1.25" />
      <circle cx="12" cy="8" r="1.25" />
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

function DownChevron() {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 16 16"
      className="h-3.5 w-3.5 stroke-current"
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
    >
      <path d="M4 6L8 10L12 6" strokeWidth="1.4" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

function ClientList({
  clients,
  loading,
  query,
  sortBy,
  sortDirection,
  onQueryChange,
  onSortByChange,
  onSortDirectionChange,
  onOpenClient,
  onCreateClient,
}) {
  const [searchInput, setSearchInput] = useState(query);
  const [rowsPerPage, setRowsPerPage] = useState(DEFAULT_ROWS_PER_PAGE);
  const [page, setPage] = useState(1);

  useEffect(() => {
    setSearchInput(query);
  }, [query]);

  useEffect(() => {
    setPage(1);
  }, [clients.length, rowsPerPage]);

  const totalPages = useMemo(
    () => Math.max(1, Math.ceil(clients.length / rowsPerPage)),
    [clients.length, rowsPerPage]
  );

  const currentPage = Math.min(page, totalPages);
  const startIndex = (currentPage - 1) * rowsPerPage;
  const visibleClients = clients.slice(startIndex, startIndex + rowsPerPage);

  const handleSearch = () => {
    setPage(1);
    onQueryChange(searchInput.trim());
  };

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

  return (
    <div className="space-y-5">
      <div className="flex flex-col gap-3 xl:flex-row xl:items-center xl:justify-between">
        <div className="flex min-w-0 flex-1 flex-wrap items-center gap-2.5">
          <input
            id="client-search"
            value={searchInput}
            placeholder="Search clients..."
            onChange={(event) => setSearchInput(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === 'Enter') {
                handleSearch();
              }
            }}
            aria-label="Search clients"
            className="h-10 w-full rounded-md border border-crm-border bg-crm-surface px-3 text-sm text-crm-text placeholder:text-crm-textMuted/80 focus:border-crm-primary focus:outline-none focus:ring-2 focus:ring-crm-primary/50 sm:w-[240px]"
          />

          <Button
            variant="primary"
            onClick={handleSearch}
            className="h-10 shrink-0 px-6"
          >
            Search
          </Button>

          <Button
            variant="primary"
            onClick={onCreateClient}
            className="h-10 shrink-0 px-5"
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

      {loading ? <SkeletonRows rows={6} columns={7} /> : null}

      {!loading && clients.length > 0 ? (
        <>
          <div className="overflow-hidden rounded-panel border border-crm-border bg-crm-surface shadow-panel">
            <div className="overflow-x-auto">
              <table className="min-w-[1020px] w-full text-sm">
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
                    <th className="w-12 px-4 py-4 text-right">
                      <span className="sr-only">Actions</span>
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-crm-border">
                  {visibleClients.map((client) => {
                    const nameParts = splitName(client.fullName);
                    const isVerified = client.verificationStatus === 'verified';

                    return (
                      <tr key={client.id} className="transition-colors hover:bg-crm-surfaceAlt/50">
                        <td className="px-4 py-3.5 align-top text-crm-text">{client.id}</td>
                        <td className="px-4 py-3.5 align-top text-crm-text">{nameParts.firstName}</td>
                        <td className="px-4 py-3.5 align-top text-crm-text">{nameParts.lastName}</td>
                        <td className="px-4 py-3.5 align-top text-crm-text">{client.email}</td>
                        <td className="px-4 py-3.5 align-top text-crm-text">{client.phone}</td>
                        <td className="px-4 py-3.5 align-top">
                          <span
                            className={`inline-flex items-center rounded-full border px-2.5 py-1 text-[11px] font-semibold tracking-wide ${
                              isVerified
                                ? 'border-crm-success/40 bg-crm-success/20 text-crm-text'
                                : 'border-crm-border bg-crm-surfaceAlt text-crm-text'
                            }`}
                          >
                            {getStatusLabel(client.verificationStatus)}
                          </span>
                        </td>
                        <td className="px-4 py-3.5 text-right align-top">
                          <button
                            type="button"
                            onClick={() => onOpenClient(client.id)}
                            className="inline-flex h-8 w-8 items-center justify-center rounded-md border border-transparent text-crm-textMuted transition-colors hover:border-crm-border hover:bg-crm-surfaceAlt hover:text-crm-text"
                            aria-label={`Open ${client.fullName}`}
                          >
                            <MoreIcon />
                          </button>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </div>

          <div className="flex flex-col gap-3 pt-1 sm:flex-row sm:items-center sm:justify-end">
            <div className="flex items-center gap-2 text-sm text-crm-textMuted">
              <span>Rows per page</span>
              <div className="relative">
                <select
                  value={rowsPerPage}
                  onChange={(event) => setRowsPerPage(Number(event.target.value))}
                  className="h-9 appearance-none rounded-md border border-crm-border bg-crm-surface py-0 pl-3 pr-8 text-sm text-crm-text focus:border-crm-primary focus:outline-none focus:ring-2 focus:ring-crm-primary/50"
                  aria-label="Rows per page"
                >
                  <option value={10}>10</option>
                  <option value={20}>20</option>
                  <option value={50}>50</option>
                </select>
                <span className="pointer-events-none absolute inset-y-0 right-2 inline-flex items-center text-crm-textMuted">
                  <DownChevron />
                </span>
              </div>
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

      {!loading && clients.length === 0 ? (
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
