import Input from '../../components/common/Input';
import Select from '../../components/common/Select';
import Button from '../../components/common/Button';
import Table from '../../components/common/Table';
import Badge from '../../components/common/Badge';
import SkeletonRows from '../../components/feedback/SkeletonRows';
import { ROLES } from '../../config/roles';
import { formatDateTime } from '../../utils/formatters';

const roleLabelMap = {
  [ROLES.ROOT]: 'root',
  [ROLES.ADMIN]: 'admin',
  [ROLES.AGENT]: 'agent',
};

const toIntegerUserId = (value) => {
  if (value === null || value === undefined) {
    return '-';
  }

  const normalized = String(value).trim();
  if (!normalized) {
    return '-';
  }

  const digits = normalized.match(/\d+/g)?.join('') || '';
  if (!digits) {
    return normalized;
  }

  return Number.parseInt(digits, 10);
};

function UserListTable({
  users,
  loading,
  actionLoading,
  filters,
  onFilterChange,
  onCreateUser,
  onEdit,
  onDisable,
  onEnable,
  onResetPassword,
}) {
  const columns = [
    {
      key: 'id',
      header: 'User ID',
      render: (row) => toIntegerUserId(row.id),
    },
    {
      key: 'firstName',
      header: 'First Name',
      render: (row) => row.firstName || '-',
    },
    {
      key: 'lastName',
      header: 'Last Name',
      render: (row) => row.lastName || '-',
    },
    {
      key: 'email',
      header: 'Email',
      render: (row) => row.email,
    },
    {
      key: 'role',
      header: 'Role',
      render: (row) => <Badge label={roleLabelMap[row.role] || row.role} variant="info" />,
    },
    {
      key: 'status',
      header: 'Status',
      render: (row) =>
        row.isActive ? (
          <Badge label="Active" variant="success" />
        ) : (
          <Badge label="Disabled" variant="danger" />
        ),
    },
    {
      key: 'createdAt',
      header: 'Created',
      render: (row) => formatDateTime(row.createdAt),
    },
    {
      key: 'lastLoginAt',
      header: 'Last Login',
      render: (row) => formatDateTime(row.lastLoginAt),
    },
    {
      key: 'actions',
      header: 'Actions',
      render: (row) => {
        const isRoot = row.role === ROLES.ROOT;

        return (
          <div className="flex flex-wrap gap-2">
            <Button variant="ghost" size="sm" onClick={() => onEdit(row)} disabled={actionLoading}>
              Edit
            </Button>
            <Button
              variant="secondary"
              size="sm"
              onClick={() => onResetPassword(row)}
              disabled={actionLoading}
            >
              Reset Password
            </Button>
            <Button
              variant={row.isActive ? 'danger' : 'secondary'}
              size="sm"
              onClick={() => (row.isActive ? onDisable(row) : onEnable(row))}
              disabled={actionLoading || isRoot}
            >
              {row.isActive ? 'Disable' : 'Enable'}
            </Button>
          </div>
        );
      },
    },
  ];

  return (
    <div className="space-y-4">
      <div className="grid gap-3 xl:grid-cols-[minmax(0,1.7fr)_minmax(0,1fr)_minmax(0,1fr)_minmax(180px,0.8fr)]">
        <Input
          id="user-search"
          label="Search"
          placeholder="Search by email or name"
          value={filters.search}
          onChange={(event) => onFilterChange('search', event.target.value)}
          aria-label="Search users"
        />

        <Select
          id="user-status"
          label="Status"
          value={filters.status}
          onChange={(event) => onFilterChange('status', event.target.value)}
          options={[
            { label: 'All', value: 'all' },
            { label: 'Active', value: 'active' },
            { label: 'Disabled', value: 'disabled' },
          ]}
          aria-label="Filter by status"
        />

        <Select
          id="user-role"
          label="Role"
          value={filters.role}
          onChange={(event) => onFilterChange('role', event.target.value)}
          options={[
            { label: 'All', value: 'all' },
            { label: 'Root', value: ROLES.ROOT },
            { label: 'Admin', value: ROLES.ADMIN },
            { label: 'Agent', value: ROLES.AGENT },
          ]}
          aria-label="Filter by role"
        />

        <div className="flex items-end">
          <Button className="w-full" onClick={onCreateUser}>
            Create User
          </Button>
        </div>
      </div>

      {loading ? (
        <SkeletonRows rows={6} columns={9} />
      ) : (
        <Table columns={columns} rows={users} emptyState="No users found." />
      )}
    </div>
  );
}

export default UserListTable;
