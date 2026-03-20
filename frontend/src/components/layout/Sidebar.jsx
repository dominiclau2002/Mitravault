import { NavLink } from 'react-router-dom';
import { ROLE_LABELS, ROLES } from '../../config/roles';
import { NAV_ITEMS } from '../../utils/constants';
import AdminNav from './AdminNav';

const linkClass = ({ isActive }) =>
  `block rounded-md px-3 py-2 text-sm transition-colors ${
    isActive
      ? 'bg-crm-primary/20 text-crm-primary'
      : 'text-crm-textMuted hover:bg-crm-surfaceAlt hover:text-crm-text'
  }`;

function Sidebar({ user, role, open, onNavigate }) {
  const items = NAV_ITEMS[role] || [];
  const isAdminRole = role === ROLES.ROOT || role === ROLES.ADMIN;

  return (
    <>
      <aside
        className={`fixed flex flex-col justify-between inset-y-14 left-0 z-20 w-64 border-r border-crm-border bg-crm-surface p-4 transition-transform md:static md:inset-auto md:translate-x-0 ${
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
          <div className="mt-4 border-t border-crm-border pt-4 px-1 pb-2">
            <p className="truncate text-sm font-medium text-crm-text" title={user.email}>
              {user.email}
            </p>
            <p className="mt-0.5 text-xs tracking-wide text-crm-textMuted uppercase">
              {ROLE_LABELS[user.role] || user.role}
            </p>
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
