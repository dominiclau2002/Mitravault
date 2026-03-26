import { useEffect, useMemo, useState } from 'react';
import Button from '../../components/common/Button';
import EmptyState from '../../components/feedback/EmptyState';
import SkeletonRows from '../../components/feedback/SkeletonRows';
import { ROLE_LABELS, ROLES } from '../../config/roles';

const DEFAULT_SORT = {
  by: 'id',
  direction: 'asc',
};

const normalizeSortId = (value) => {
  const raw = String(value ?? '').trim();
  const numeric = Number.parseInt(raw.replace(/[^\d-]/g, ''), 10);

  if (Number.isNaN(numeric)) {
    return Number.MAX_SAFE_INTEGER;
  }

  return numeric;
};

const getRowValue = (user, field) => {
  if (field === 'id') {
    return normalizeSortId(user.id);
  }

  if (field === 'firstName') {
    return String(user.firstName || '').toLowerCase();
  }

  return '';
};

const getRoleBadgeClass = (role) => {
  if (role === ROLES.ADMIN || role === ROLES.ROOT) {
    return 'border border-transparent bg-crm-text text-crm-bg';
  }

  return 'border border-crm-border bg-crm-surfaceAlt text-crm-textMuted';
};

const getStatusBadgeClass = (isActive) => {
  if (isActive) {
    return 'border border-transparent bg-crm-text text-crm-bg';
  }

  return 'border border-crm-border bg-crm-surfaceAlt text-crm-textMuted';
};

function SortIcon({ active, direction }) {
  const upStrokeClass =
    active && direction === 'asc' ? 'stroke-crm-primary' : 'stroke-crm-textMuted/70';
  const downStrokeClass =
    active && direction === 'desc' ? 'stroke-crm-primary' : 'stroke-crm-textMuted/70';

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
      <path
        strokeLinecap="round"
        strokeLinejoin="round"
        d="M10.5 6h9.75M10.5 6a1.5 1.5 0 1 1-3 0m3 0a1.5 1.5 0 1 0-3 0M3.75 6H7.5m3 12h9.75m-9.75 0a1.5 1.5 0 0 1-3 0m3 0a1.5 1.5 0 0 0-3 0m-3.75 0H7.5m9-6h3.75m-3.75 0a1.5 1.5 0 0 1-3 0m3 0a1.5 1.5 0 0 0-3 0m-9.75 0h9.75"
      />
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

function UserListTable({
  users,
  loading,
  actionLoading,
  currentUserId,
  onCreateUser,
  onEdit,
  onDisable,
  onEnable,
  onDelete,
  onResetPassword,
}) {
  const [searchInput, setSearchInput] = useState('');
  const [searchTerm, setSearchTerm] = useState('');
  const [sortBy, setSortBy] = useState(DEFAULT_SORT.by);
  const [sortDirection, setSortDirection] = useState(DEFAULT_SORT.direction);
  const [openActionUserId, setOpenActionUserId] = useState(null);

  useEffect(() => {
    if (openActionUserId === null) {
      return undefined;
    }

    const handlePointerDown = (event) => {
      const actionContainer = event.target.closest('[data-user-actions="true"]');

      if (!actionContainer) {
        setOpenActionUserId(null);
      }
    };

    const handleEscape = (event) => {
      if (event.key === 'Escape') {
        setOpenActionUserId(null);
      }
    };

    document.addEventListener('mousedown', handlePointerDown);
    document.addEventListener('keydown', handleEscape);
    return () => {
      document.removeEventListener('mousedown', handlePointerDown);
      document.removeEventListener('keydown', handleEscape);
    };
  }, [openActionUserId]);

  const filteredUsers = useMemo(() => {
    const normalizedSearch = searchTerm.trim().toLowerCase();

    if (!normalizedSearch) {
      return users;
    }

    return users.filter((user) =>
      [user.id, user.firstName, user.lastName, user.email]
        .filter(Boolean)
        .some((value) => String(value).toLowerCase().includes(normalizedSearch))
    );
  }, [users, searchTerm]);

  const sortedUsers = useMemo(() => {
    const directionMultiplier = sortDirection === 'asc' ? 1 : -1;

    return [...filteredUsers].sort((left, right) => {
      const leftValue = getRowValue(left, sortBy);
      const rightValue = getRowValue(right, sortBy);

      if (leftValue < rightValue) {
        return -1 * directionMultiplier;
      }

      if (leftValue > rightValue) {
        return 1 * directionMultiplier;
      }

      return 0;
    });
  }, [filteredUsers, sortBy, sortDirection]);

  const handleSort = (field) => {
    if (sortBy === field) {
      setSortDirection((previous) => (previous === 'asc' ? 'desc' : 'asc'));
      return;
    }

    setSortBy(field);
    setSortDirection('asc');
  };

  const handleSearchSubmit = (event) => {
    event.preventDefault();
    setSearchTerm(searchInput);
  };

  return (
    <div className="space-y-5">
      <div className="space-y-4">
        <Button className="h-10 rounded-xl px-5" onClick={onCreateUser} disabled={actionLoading}>
          Create New User
        </Button>

        <div className="flex flex-col gap-3 xl:flex-row xl:items-center xl:justify-between">
          <form
            className="flex min-w-0 flex-1 flex-wrap items-center gap-2.5"
            onSubmit={handleSearchSubmit}
          >
            <input
              id="user-search"
              value={searchInput}
              placeholder="Search users..."
              onChange={(event) => setSearchInput(event.target.value)}
              aria-label="Search users"
              className="h-10 w-full rounded-xl border border-crm-border bg-crm-surface px-4 text-sm text-crm-text placeholder:text-crm-textMuted/80 transition-shadow focus:border-crm-primary focus:outline-none focus:ring-2 focus:ring-crm-primary/50 sm:w-[260px]"
            />

            <Button type="submit" className="h-10 shrink-0 rounded-xl px-5">
              Search
            </Button>
          </form>

          <div className="flex justify-start xl:justify-end">
            <button
              type="button"
              className="inline-flex h-10 items-center gap-2 rounded-xl border border-crm-border bg-crm-surface px-4 text-sm font-semibold text-crm-text transition-colors hover:bg-crm-surfaceAlt"
              aria-label="View options"
            >
              <ViewIcon />
              <span>View</span>
            </button>
          </div>
        </div>
      </div>

      {loading ? <SkeletonRows rows={6} columns={7} /> : null}

      {!loading && sortedUsers.length > 0 ? (
        <div className="overflow-hidden rounded-panel border border-crm-border bg-transparent">
          <div className="overflow-x-auto">
            <table className="min-w-[980px] w-full text-sm">
              <thead className="border-b border-crm-border">
                <tr>
                  <th
                    className="w-[16%] px-4 py-4 text-left text-sm font-semibold text-crm-text"
                    aria-sort={
                      sortBy === 'id'
                        ? sortDirection === 'asc'
                          ? 'ascending'
                          : 'descending'
                        : 'none'
                    }
                  >
                    <button
                      type="button"
                      className="inline-flex items-center gap-2 text-left transition-colors hover:text-crm-primary"
                      onClick={() => handleSort('id')}
                    >
                      User ID
                      <SortIcon active={sortBy === 'id'} direction={sortDirection} />
                    </button>
                  </th>
                  <th
                    className="w-[18%] px-4 py-4 text-left text-sm font-semibold text-crm-text"
                    aria-sort={
                      sortBy === 'firstName'
                        ? sortDirection === 'asc'
                          ? 'ascending'
                          : 'descending'
                        : 'none'
                    }
                  >
                    <button
                      type="button"
                      className="inline-flex items-center gap-2 text-left transition-colors hover:text-crm-primary"
                      onClick={() => handleSort('firstName')}
                    >
                      First Name
                      <SortIcon active={sortBy === 'firstName'} direction={sortDirection} />
                    </button>
                  </th>
                  <th className="w-[18%] px-4 py-4 text-left text-sm font-semibold text-crm-text">
                    Last Name
                  </th>
                  <th className="w-[28%] px-4 py-4 text-left text-sm font-semibold text-crm-text">
                    Email
                  </th>
                  <th className="w-[10%] px-4 py-4 text-left text-sm font-semibold text-crm-text">
                    Role
                  </th>
                  <th className="w-[10%] px-4 py-4 text-left text-sm font-semibold text-crm-text">
                    Status
                  </th>
                  <th className="w-12 px-4 py-4 text-right">
                    <span className="sr-only">Actions</span>
                  </th>
                </tr>
              </thead>
              <tbody className="divide-y divide-crm-border">
                {sortedUsers.map((user) => {
                  const roleLabel = ROLE_LABELS[user.role] || String(user.role || '').toUpperCase();
                  const isRoot = user.role === ROLES.ROOT;
                  const isSelf = user.id === currentUserId;
                  const rowMenuOpen = openActionUserId === user.id;

                  return (
                    <tr key={user.id} className="transition-colors hover:bg-crm-surfaceAlt/50">
                      <td className="px-4 py-3.5 align-top text-crm-text">{user.id || '-'}</td>
                      <td className="px-4 py-3.5 align-top text-crm-text">
                        {user.firstName || '-'}
                      </td>
                      <td className="px-4 py-3.5 align-top text-crm-text">
                        {user.lastName || '-'}
                      </td>
                      <td className="px-4 py-3.5 align-top text-crm-text">{user.email || '-'}</td>
                      <td className="px-4 py-3.5 align-top">
                        <span
                          className={`inline-flex items-center rounded-full px-3 py-1 text-xs font-semibold uppercase tracking-wide ${getRoleBadgeClass(user.role)}`}
                        >
                          {roleLabel}
                        </span>
                      </td>
                      <td className="px-4 py-3.5 align-top">
                        <span
                          className={`inline-flex items-center rounded-full px-3 py-1 text-xs font-semibold uppercase tracking-wide ${getStatusBadgeClass(user.isActive)}`}
                        >
                          {user.isActive ? 'ACTIVE' : 'DISABLED'}
                        </span>
                      </td>
                      <td
                        className="relative px-4 py-3.5 text-right align-top"
                        data-user-actions="true"
                      >
                        <button
                          type="button"
                          onClick={() =>
                            setOpenActionUserId((previous) =>
                              previous === user.id ? null : user.id
                            )
                          }
                          className="inline-flex h-8 w-8 items-center justify-center rounded-md border border-transparent text-crm-textMuted transition-colors hover:border-crm-border hover:bg-crm-surfaceAlt hover:text-crm-text"
                          aria-label={`User actions for ${user.email}`}
                          aria-expanded={rowMenuOpen}
                        >
                          <MoreIcon />
                        </button>

                        {rowMenuOpen ? (
                          <div className="absolute right-4 top-12 z-40 w-44 overflow-hidden rounded-lg border border-crm-border bg-crm-surface shadow-[0_16px_30px_rgba(0,0,0,0.45)]">
                            <button
                              type="button"
                              className="w-full px-3 py-2 text-left text-sm text-crm-text transition-colors hover:bg-crm-surfaceAlt disabled:cursor-not-allowed disabled:opacity-40"
                              onClick={() => {
                                setOpenActionUserId(null);
                                onEdit(user);
                              }}
                              disabled={actionLoading}
                            >
                              Edit User
                            </button>
                            {!isSelf ? (
                              <button
                                type="button"
                                className="w-full px-3 py-2 text-left text-sm text-crm-text transition-colors hover:bg-crm-surfaceAlt disabled:cursor-not-allowed disabled:opacity-40"
                                onClick={() => {
                                  setOpenActionUserId(null);
                                  onResetPassword(user);
                                }}
                                disabled={actionLoading}
                              >
                                Reset Password
                              </button>
                            ) : null}
                            {!isSelf ? (
                              <button
                                type="button"
                                className="w-full px-3 py-2 text-left text-sm text-crm-danger transition-colors hover:bg-crm-surfaceAlt disabled:cursor-not-allowed disabled:opacity-40"
                                onClick={() => {
                                  setOpenActionUserId(null);
                                  if (user.isActive) {
                                    onDisable(user);
                                  } else {
                                    onEnable(user);
                                  }
                                }}
                                disabled={actionLoading || isRoot}
                              >
                                {user.isActive ? 'Disable User' : 'Enable User'}
                              </button>
                            ) : null}
                            {!user.isActive ? (
                              <button
                                type="button"
                                className="w-full px-3 py-2 text-left text-sm text-crm-danger transition-colors hover:bg-crm-surfaceAlt disabled:cursor-not-allowed disabled:opacity-40"
                                onClick={() => {
                                  setOpenActionUserId(null);
                                  onDelete(user);
                                }}
                                disabled={actionLoading || isRoot}
                              >
                                Delete User
                              </button>
                            ) : null}
                          </div>
                        ) : null}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      ) : null}

      {!loading && sortedUsers.length === 0 ? (
        <EmptyState
          title="No users found"
          message="Try a different search term or create a new user."
          actionLabel="Create User"
          onAction={onCreateUser}
        />
      ) : null}
    </div>
  );
}

export default UserListTable;
