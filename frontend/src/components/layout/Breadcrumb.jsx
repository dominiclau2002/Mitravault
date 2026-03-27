import { Link, useLocation } from 'react-router-dom';
import useAuth from '../../hooks/useAuth';
import { DASHBOARD_PATHS, ROLES } from '../../config/roles';

/**
 * Maps known path segments to user-friendly labels.
 * Dynamic segments (e.g. :clientId) are displayed as-is.
 */
const SEGMENT_LABELS = {
  users: 'Users',
  clients: 'Clients',
  accounts: 'Accounts',
  transactions: 'Transactions',
  profile: 'Profile',
  help: 'Help',
  settings: 'Settings',
};

/** Top-level role segments that should be hidden from the breadcrumb. */
const ROLE_SEGMENTS = new Set(['admin', 'agent']);

function ChevronSeparator() {
  return (
    <svg
      aria-hidden="true"
      viewBox="0 0 8 12"
      className="h-3 w-3 shrink-0 fill-none stroke-crm-textMuted/60"
      xmlns="http://www.w3.org/2000/svg"
    >
      <path d="M1.5 1L6.5 6L1.5 11" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

function Breadcrumb() {
  const { pathname } = useLocation();
  const { role } = useAuth();
  
  const dashboardPath = DASHBOARD_PATHS[role] || '/';

  // Split the path into segments, filtering out empty strings
  const segments = pathname.split('/').filter(Boolean);

  if (segments.length === 0) {
    return null;
  }

  // Filter out role-level segments (admin, agent) and build crumbs from the rest
  const filteredSegments = segments.filter((seg) => !ROLE_SEGMENTS.has(seg));

  // If no segments remain after filtering (e.g. /admin or /agent dashboard),
  // hide the breadcrumb entirely
  if (filteredSegments.length === 0) {
    return null;
  }

  const crumbs = filteredSegments.map((segment, index) => {
    // Rebuild the actual path including role segments for correct linking
    const segmentIndex = segments.indexOf(segment);
    let path = '/' + segments.slice(0, segmentIndex + 1).join('/');

    // Handle missing parent routes for top-level entities
    if (path === '/clients') {
      path = role === ROLES.AGENT ? '/agent/clients' : '/admin/users';
    } else if (path === '/accounts') {
      path = role === ROLES.AGENT ? '/agent/clients' : '/admin/users';
    }

    const label = SEGMENT_LABELS[segment] || decodeURIComponent(segment);
    const isLast = index === filteredSegments.length - 1;

    return { label, path, isLast };
  });

  return (
    <nav
      aria-label="Breadcrumb"
      className="px-4 py-2 sm:px-6"
    >
      <ol className="flex items-center gap-2 text-sm">
        <li className="flex items-center gap-2">
          <Link
            to={dashboardPath}
            className="text-crm-textMuted transition-colors hover:text-crm-text"
          >
            Dashboard
          </Link>
        </li>

        {crumbs.map((crumb) => (
          <li key={crumb.path} className="flex items-center gap-2">
            <ChevronSeparator />
            {crumb.isLast ? (
              <span className="font-medium text-crm-text" aria-current="page">
                {crumb.label}
              </span>
            ) : (
              <Link
                to={crumb.path}
                className="text-crm-textMuted transition-colors hover:text-crm-text"
              >
                {crumb.label}
              </Link>
            )}
          </li>
        ))}
      </ol>
    </nav>
  );
}

export default Breadcrumb;
