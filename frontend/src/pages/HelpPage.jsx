import useAuth from '../hooks/useAuth';
import { ROLES } from '../config/roles';

function HelpPage() {
  const { role } = useAuth();
  const isAdminRole = role === ROLES.ROOT || role === ROLES.ADMIN;

  return (
    <div className="space-y-4 p-4">
      <section className="min-h-[calc(100vh-112px)] overflow-hidden">
        <header className="border-b border-crm-border px-4 py-4 sm:px-5">
          <h1 className="text-3xl font-semibold text-crm-text">Help</h1>
        </header>

        <div className="max-w-3xl space-y-8 p-4 sm:p-5">
          <section className="space-y-3">
            <h2 className="text-lg font-semibold text-crm-text">Need Assistance?</h2>
            <p className="text-sm text-crm-text">
              If you run into issues, contact the support team with your account email and a short description.
            </p>
          </section>

          <section className="space-y-3">
            <h2 className="text-lg font-semibold text-crm-text">Common Actions</h2>
            <ol className="space-y-2 text-sm text-crm-textMuted">
              <li>1. Use Profile to update your display details.</li>
              <li>
                2.{' '}
                {isAdminRole
                  ? 'Use Users manage Agents of Scrooge Global Bank'
                  : 'Use Transactions to review account flow and filters.'}
              </li>
              <li>
                3.{' '}
                {isAdminRole
                  ? 'Use Transactions to monitor all transactions of Scrooge Global Bank'
                  : 'Use Client Management to manage your clients&apos; details and accounts.'}
              </li>
              <li>4. Contact support if access or data appears incorrect.</li>
            </ol>
          </section>
        </div>
      </section>
    </div>
  );
}

export default HelpPage;
