import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, NavLink } from 'react-router-dom';
import { ROLE_LABELS, ROLES } from '../../config/roles';
import { NAV_ITEMS } from '../../utils/constants';
import AdminNav from './AdminNav';

const linkClass = ({ isActive }) =>
  `block rounded-md px-3 py-2 text-sm transition-colors ${
    isActive
      ? 'bg-crm-primary/20 text-crm-primary'
      : 'text-crm-textMuted hover:bg-crm-surfaceAlt hover:text-crm-text'
  }`;

const deriveDisplayName = (user) => {
  const fullName = `${String(user?.firstName || '').trim()} ${String(user?.lastName || '').trim()}`.trim();
  if (fullName) return fullName;
  return String(user?.email || '').trim() || 'User';
};

const deriveInitials = (value) => {
  const parts = String(value || '')
    .trim()
    .split(/\s+/)
    .filter(Boolean);

  if (parts.length === 0) {
    return 'U';
  }

  if (parts.length === 1) {
    return parts[0].slice(0, 2).toUpperCase();
  }

  return `${parts[0][0] || ''}${parts[1][0] || ''}`.toUpperCase();
};

function Sidebar({ user, role, open, onNavigate, onLogout }) {
  const items = NAV_ITEMS[role] || [];
  const isAdminRole = role === ROLES.ROOT || role === ROLES.ADMIN;
  const [accountMenuOpen, setAccountMenuOpen] = useState(false);
  const accountMenuRef = useRef(null);

  const displayName = useMemo(() => deriveDisplayName(user), [user]);
  const initials = useMemo(() => deriveInitials(displayName), [displayName]);
  const profilePath = isAdminRole ? '/admin/profile' : '/profile';
  const settingsPath = isAdminRole ? '/admin/settings' : null;
  const helpPath = '/help';

  useEffect(() => {
    if (!accountMenuOpen) {
      return undefined;
    }

    const handleDocumentClick = (event) => {
      if (accountMenuRef.current && !accountMenuRef.current.contains(event.target)) {
        setAccountMenuOpen(false);
      }
    };

    const handleEscape = (event) => {
      if (event.key === 'Escape') {
        setAccountMenuOpen(false);
      }
    };

    document.addEventListener('mousedown', handleDocumentClick);
    document.addEventListener('keydown', handleEscape);

    return () => {
      document.removeEventListener('mousedown', handleDocumentClick);
      document.removeEventListener('keydown', handleEscape);
    };
  }, [accountMenuOpen]);

  useEffect(() => {
    if (!open) {
      setAccountMenuOpen(false);
    }
  }, [open]);

  return (
    <>
      <aside
        className={`fixed inset-y-14 left-0 z-20 flex w-64 shrink-0 flex-col justify-between overflow-y-auto border-r border-crm-border bg-crm-surface p-4 transition-transform md:relative md:inset-auto md:z-auto md:translate-x-0 ${
          open ? 'translate-x-0' : '-translate-x-full'
        }`}
      >
        <div>
          {isAdminRole ? (
            <AdminNav onNavigate={onNavigate} />
          ) : (
            <nav className="space-y-1">
              {items.map((item) => (
                <NavLink
                  key={item.path}
                  to={item.path}
                  end={item.end}
                  className={linkClass}
                  onClick={onNavigate}
                >
                  {item.label}
                </NavLink>
              ))}
            </nav>
          )}
        </div>
        
        {user ? (
          <div ref={accountMenuRef} className="relative mt-4 border-t border-crm-border pt-4 px-1 pb-2">
            {accountMenuOpen ? (
              <div className="absolute bottom-full left-1 right-1 z-30 mb-2 rounded-xl border border-crm-border/80 bg-crm-bg/95 p-2 shadow-[0_18px_45px_rgba(2,8,23,0.45)] backdrop-blur-sm">
                {settingsPath ? (
                  <Link
                    to={settingsPath}
                    onClick={() => {
                      setAccountMenuOpen(false);
                      onNavigate?.();
                    }}
                    className="block rounded-md px-3 py-2 text-sm text-crm-text transition-colors hover:bg-crm-surface hover:text-crm-primary"
                  >
                    Settings
                  </Link>
                ) : null}
                <Link
                  to={profilePath}
                  onClick={() => {
                    setAccountMenuOpen(false);
                    onNavigate?.();
                  }}
                  className="block rounded-md px-3 py-2 text-sm text-crm-text transition-colors hover:bg-crm-surface hover:text-crm-primary"
                >
                  Profile
                </Link>
                <Link
                  to={helpPath}
                  onClick={() => {
                    setAccountMenuOpen(false);
                    onNavigate?.();
                  }}
                  className="mt-1 block rounded-md px-3 py-2 text-sm text-crm-text transition-colors hover:bg-crm-surface hover:text-crm-primary"
                >
                  Help
                </Link>
                <button
                  type="button"
                  onClick={() => {
                    setAccountMenuOpen(false);
                    onNavigate?.();
                    onLogout?.();
                  }}
                  className="mt-1 block w-full rounded-md px-3 py-2 text-left text-sm text-crm-text transition-colors hover:bg-crm-surface hover:text-crm-danger"
                >
                  Log out
                </button>
              </div>
            ) : null}

            <button
              type="button"
              onClick={() => setAccountMenuOpen((previous) => !previous)}
              className={`flex w-full items-center gap-3 rounded-xl border px-3 py-2 text-left transition-colors ${
                accountMenuOpen
                  ? 'border-crm-border bg-crm-surfaceAlt'
                  : 'border-transparent bg-transparent hover:border-crm-border hover:bg-crm-surfaceAlt'
              }`}
              aria-expanded={accountMenuOpen}
              aria-label="Open account menu"
            >
              <span className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-slate-500/40 text-sm font-semibold text-crm-text">
                {initials}
              </span>
              <span className="min-w-0 flex-1">
                <span className="block truncate text-sm font-medium text-crm-text" title={displayName}>
                  {displayName}
                </span>
                <span className="mt-0.5 block truncate text-xs tracking-wide text-crm-textMuted uppercase">
                  {ROLE_LABELS[user.role] || user.role}
                </span>
              </span>
            </button>
          </div>
        ) : null}
      </aside>
      {open ? (
        <button
          type="button"
          className="fixed inset-0 top-14 z-10 bg-black/50 md:hidden"
          onClick={onNavigate}
          aria-label="Close sidebar"
        />
      ) : null}
    </>
  );
}

export default Sidebar;
