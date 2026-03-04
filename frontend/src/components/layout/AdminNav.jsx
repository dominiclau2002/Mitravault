import { NavLink } from 'react-router-dom';
import { ADMIN_NAV_ITEMS } from '../../utils/constants';

const linkClass = ({ isActive }) =>
  `block rounded-md px-3 py-2 text-sm transition-colors ${
    isActive
      ? 'bg-crm-primary/20 text-crm-primary'
      : 'text-crm-textMuted hover:bg-crm-surfaceAlt hover:text-crm-text'
  }`;

function AdminNav({ onNavigate }) {
  return (
    <nav className="space-y-1">
      {ADMIN_NAV_ITEMS.map((item) => (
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
  );
}

export default AdminNav;
