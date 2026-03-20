import { Link } from 'react-router-dom';
import Button from '../common/Button';
import { APP_NAME } from '../../utils/constants';
import { ROLE_LABELS, ROLES } from '../../config/roles';
import logo from '../../assets/logos/crm-mark.svg';
import { useTheme } from '../../hooks/useTheme';

function SunIcon() {
  return (
    <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" strokeWidth={1.5} stroke="currentColor" className="h-5 w-5">
      <path strokeLinecap="round" strokeLinejoin="round" d="M12 3v2.25m6.364.386l-1.591 1.591M21 12h-2.25m-.386 6.364l-1.591-1.591M12 18.75V21m-4.773-4.227l-1.591 1.591M5.25 12H3m4.227-4.773L5.636 5.636M15.75 12a3.75 3.75 0 11-7.5 0 3.75 3.75 0 017.5 0z" />
    </svg>
  );
}

function MoonIcon() {
  return (
    <svg xmlns="http://www.w3.org/2000/svg" fill="none" viewBox="0 0 24 24" strokeWidth={1.5} stroke="currentColor" className="h-5 w-5">
      <path strokeLinecap="round" strokeLinejoin="round" d="M21.752 15.002A9.718 9.718 0 0118 15.75c-5.385 0-9.75-4.365-9.75-9.75 0-1.33.266-2.597.748-3.752A9.753 9.753 0 003 11.25C3 16.635 7.365 21 12.75 21a9.753 9.753 0 009.002-5.998z" />
    </svg>
  );
}

function Navbar({ user, onLogout, onToggleSidebar }) {
  const homePath = user?.role === ROLES.AGENT ? '/agent' : '/admin';
  const { theme, toggleTheme } = useTheme();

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
            ☰
          </button>
          <Link to={homePath} className="flex items-center gap-2">
            <img src={logo} alt={`${APP_NAME} logo`} className="h-6 w-6" />
            <span className="text-sm font-semibold tracking-wide text-crm-text">{APP_NAME}</span>
          </Link>
        </div>

        <div className="flex items-center gap-4">
          <button
            type="button"
            onClick={toggleTheme}
            className="inline-flex h-8 w-8 items-center justify-center rounded-full text-crm-textMuted transition-colors hover:bg-crm-surfaceAlt hover:text-crm-primary"
            aria-label="Toggle theme"
          >
            {theme === 'light' ? <MoonIcon /> : <SunIcon />}
          </button>
          
          <Button variant="secondary" size="sm" onClick={onLogout} aria-label="Log out">
            Logout
          </Button>
        </div>
      </div>
    </header>
  );
}

export default Navbar;
