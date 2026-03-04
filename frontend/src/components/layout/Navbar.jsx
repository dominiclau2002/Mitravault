import { Link } from 'react-router-dom';
import Badge from '../common/Badge';
import Button from '../common/Button';
import { APP_NAME } from '../../utils/constants';
import { ROLES } from '../../config/roles';
import logo from '../../assets/logos/crm-mark.svg';

function Navbar({ user, onLogout, onToggleSidebar }) {
  const homePath = user?.role === ROLES.AGENT ? '/agent' : '/admin';

  return (
    <header className="sticky top-0 z-30 border-b border-crm-border bg-crm-bg/95 backdrop-blur">
      <div className="mx-auto flex h-14 w-full max-w-[1600px] items-center justify-between px-4">
        <div className="flex items-center gap-3">
          <button
            type="button"
            className="inline-flex h-9 w-9 items-center justify-center rounded-md border border-crm-border bg-crm-surface text-crm-text md:hidden"
            onClick={onToggleSidebar}
            aria-label="Toggle navigation"
          >
            ?
          </button>
          <Link to={homePath} className="flex items-center gap-2">
            <img src={logo} alt={`${APP_NAME} logo`} className="h-6 w-6" />
            <span className="text-sm font-semibold tracking-wide text-crm-text">{APP_NAME}</span>
          </Link>
        </div>

        <div className="flex items-center gap-3">
          <div className="hidden text-right sm:block">
            <p className="text-sm font-medium text-crm-text">{user?.email}</p>
            <p className="text-xs text-crm-textMuted">Signed in</p>
          </div>
          <Badge label={user?.role || '-'} variant="info" />
          <Button variant="secondary" size="sm" onClick={onLogout} aria-label="Log out">
            Logout
          </Button>
        </div>
      </div>
    </header>
  );
}

export default Navbar;
