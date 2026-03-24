import { useEffect, useMemo, useState } from 'react';
import Button from '../../components/common/Button';
import EmptyState from '../../components/feedback/EmptyState';
import SkeletonRows from '../../components/feedback/SkeletonRows';
import { formatCurrency, formatDate } from '../../utils/formatters';
import { formatEnumLabel } from './accountEnums';

const DEFAULT_ROWS_PER_PAGE = 10;

const getAccountStatusLabel = (status = '') => {
  const normalized = String(status).trim().toUpperCase();

  if (!normalized) {
    return 'Unknown';
  }

  return formatEnumLabel(normalized);
};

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
      <path
        strokeLinecap="round"
        strokeLinejoin="round"
        d="M10.5 6h9.75M10.5 6a1.5 1.5 0 1 1-3 0m3 0a1.5 1.5 0 1 0-3 0M3.75 6H7.5m3 12h9.75m-9.75 0a1.5 1.5 0 0 1-3 0m3 0a1.5 1.5 0 0 0-3 0m-3.75 0H7.5m9-6h3.75m-3.75 0a1.5 1.5 0 0 1-3 0m3 0a1.5 1.5 0 0 0-3 0m-9.75 0h9.75"
      />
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

function ChevronIcon({ direction = 'left' }) {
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
      <path
        d={direction === 'left' ? leftPath : rightPath}
        strokeWidth="1.4"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function AccountList({ accounts, loading, actionLoading, onCreateAccount, onDeleteAccount }) {
  const [searchInput, setSearchInput] = useState('');
  const [rowsPerPage, setRowsPerPage] = useState(DEFAULT_ROWS_PER_PAGE);
  const [page, setPage] = useState(1);

  const filteredAccounts = useMemo(() => {
    const normalizedSearch = searchInput.trim().toLowerCase();

    if (!normalizedSearch) {
      return accounts;
    }

    return accounts.filter((account) => {
      const searchable = [
        account.id,
        account.clientID || account.clientId,
        account.accountType || account.type,
        account.currency,
        account.accountStatus || account.status,
        account.branchID ?? account.branchId,
      ];

      return searchable.some((value) => String(value || '').toLowerCase().includes(normalizedSearch));
    });
  }, [accounts, searchInput]);

  useEffect(() => {
    setPage(1);
  }, [searchInput, filteredAccounts.length, rowsPerPage]);

  const totalPages = useMemo(
    () => Math.max(1, Math.ceil(filteredAccounts.length / rowsPerPage)),
    [filteredAccounts.length, rowsPerPage]
  );

  const currentPage = Math.min(page, totalPages);
  const startIndex = (currentPage - 1) * rowsPerPage;
  const visibleAccounts = filteredAccounts.slice(startIndex, startIndex + rowsPerPage);

  const canGoPrev = currentPage > 1;
  const canGoNext = currentPage < totalPages;

  return (
    <div className="space-y-5">
      <div className="flex flex-col gap-3 xl:flex-row xl:items-center xl:justify-between">
        <div className="flex min-w-0 flex-1 flex-wrap items-center gap-2.5">
          <div className="relative w-full sm:w-[260px]">
            <div className="pointer-events-none absolute inset-y-0 left-0 flex items-center pl-3.5">
              <svg className="h-4 w-4 text-crm-textMuted" fill="none" viewBox="0 0 24 24" stroke="currentColor">
                <path
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  strokeWidth={2}
                  d="M21 21l-6-6m2-5a7 7 0 11-14 0 7 7 0 0114 0z"
                />
              </svg>
            </div>
            <input
              id="account-search"
              value={searchInput}
              placeholder="Search accounts..."
              onChange={(event) => setSearchInput(event.target.value)}
              aria-label="Search accounts"
              className="h-10 w-full rounded-full border border-crm-border bg-crm-surface pl-10 pr-4 text-sm text-crm-text placeholder:text-crm-textMuted/80 transition-shadow focus:border-crm-primary focus:outline-none focus:ring-2 focus:ring-crm-primary/50"
            />
          </div>

          <Button
            variant="secondary"
            onClick={onCreateAccount}
            className="h-10 shrink-0 rounded-full px-5"
          >
            Create New Account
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

      {loading ? <SkeletonRows rows={6} columns={9} /> : null}

      {!loading && filteredAccounts.length > 0 ? (
        <>
          <div className="overflow-hidden rounded-panel border border-crm-border bg-transparent">
            <div className="overflow-x-auto">
              <table className="min-w-[1180px] w-full text-sm">
                <thead className="border-b border-crm-border">
                  <tr>
                    <th className="w-[16%] px-4 py-4 text-left text-sm font-semibold text-crm-text">Account ID</th>
                    <th className="w-[14%] px-4 py-4 text-left text-sm font-semibold text-crm-text">Client ID</th>
                    <th className="w-[12%] px-4 py-4 text-left text-sm font-semibold text-crm-text">Account Type</th>
                    <th className="w-[9%] px-4 py-4 text-left text-sm font-semibold text-crm-text">Currency</th>
                    <th className="w-[10%] px-4 py-4 text-left text-sm font-semibold text-crm-text">Account Status</th>
                    <th className="w-[14%] px-4 py-4 text-left text-sm font-semibold text-crm-text">Opening Date</th>
                    <th className="w-[13%] px-4 py-4 text-left text-sm font-semibold text-crm-text">
                      Initial Deposit
                    </th>
                    <th className="w-[6%] px-4 py-4 text-left text-sm font-semibold text-crm-text">Branch ID</th>
                    <th className="w-[6%] px-4 py-4 text-right text-sm font-semibold text-crm-text">
                      <span className="sr-only">Actions</span>
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-crm-border">
                  {visibleAccounts.map((account) => (
                    <tr key={account.id} className="transition-colors hover:bg-crm-surfaceAlt/50">
                      <td className="px-4 py-3.5 align-top text-crm-text">{account.id}</td>
                      <td className="px-4 py-3.5 align-top text-crm-text">{account.clientID || account.clientId}</td>
                      <td className="px-4 py-3.5 align-top text-crm-text">
                        {formatEnumLabel(account.accountType || account.type)}
                      </td>
                      <td className="px-4 py-3.5 align-top text-crm-text">{account.currency}</td>
                      <td className="px-4 py-3.5 align-top text-crm-text">
                        {getAccountStatusLabel(account.accountStatus || account.status)}
                      </td>
                      <td className="px-4 py-3.5 align-top text-crm-text">
                        {formatDate(account.openingDate || account.openedAt)}
                      </td>
                      <td className="px-4 py-3.5 align-top text-crm-text">
                        {formatCurrency(account.initialDeposit ?? account.balance, account.currency)}
                      </td>
                      <td className="px-4 py-3.5 align-top text-crm-text">
                        {account.branchID ?? account.branchId ?? '-'}
                      </td>
                      <td className="px-4 py-3.5 text-right align-top">
                        <Button
                          variant="danger"
                          size="sm"
                          disabled={actionLoading}
                          onClick={() => onDeleteAccount(account)}
                        >
                          Delete
                        </Button>
                      </td>
                    </tr>
                  ))}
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
                  className="h-9 appearance-none rounded-lg border border-crm-border bg-crm-surface py-0 pl-3 pr-9 text-sm font-semibold text-crm-text transition-colors hover:bg-crm-surfaceAlt focus:border-crm-primary focus:outline-none focus:ring-2 focus:ring-crm-primary/50"
                  aria-label="Rows per page"
                >
                  <option value={10} className="bg-crm-surface text-crm-text">
                    10
                  </option>
                  <option value={20} className="bg-crm-surface text-crm-text">
                    20
                  </option>
                  <option value={50} className="bg-crm-surface text-crm-text">
                    50
                  </option>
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

      {!loading && filteredAccounts.length === 0 ? (
        <EmptyState
          title="No accounts for this client"
          message="Create a new account to get started."
          actionLabel="Create Account"
          onAction={onCreateAccount}
        />
      ) : null}
    </div>
  );
}

export default AccountList;
