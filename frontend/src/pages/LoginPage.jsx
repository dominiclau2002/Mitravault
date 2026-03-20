import { useState } from 'react';
import Button from '../components/common/Button';
import Alert from '../components/feedback/Alert';
import useAuth from '../hooks/useAuth';
import { USE_COGNITO_AUTH } from '../config/env';
import { APP_NAME } from '../utils/constants';

function LoginPage() {
  const { login } = useAuth();
  const [loading, setLoading] = useState(false);
  const [serverError, setServerError] = useState('');
  const isAuthDisabled = !USE_COGNITO_AUTH;

  const handleCognitoLogin = async () => {
    setServerError('');
    setLoading(true);

    try {
      await login();
    } catch (error) {
      setServerError(error.message || 'Unable to start Cognito login.');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="relative min-h-screen overflow-hidden bg-crm-bg text-crm-text">
      {/* Scrooge Login: Enhanced UI START */}
      <div className="pointer-events-none absolute inset-0 bg-[linear-gradient(180deg,#0c1321_0%,#070b13_70%)]" />
      <div className="pointer-events-none absolute inset-0 bg-[radial-gradient(1200px_520px_at_14%_-12%,rgba(59,130,196,0.22),transparent_60%),radial-gradient(900px_450px_at_90%_8%,rgba(59,130,196,0.14),transparent_70%)]" />
      <div className="pointer-events-none absolute left-[10%] top-24 h-44 w-44 rounded-full bg-crm-primary/20 blur-3xl" />
      <div className="pointer-events-none absolute right-[12%] top-1/3 h-56 w-56 rounded-full bg-crm-primary/15 blur-3xl" />

      <main className="relative mx-auto flex min-h-screen w-full max-w-6xl items-center px-4 py-10 sm:px-6 lg:px-10">
        <div className="w-full">
          <section
            className="grid items-center gap-10 md:gap-12 lg:grid-cols-2 lg:gap-16"
            aria-labelledby="login-page-title"
          >
            <aside className="order-2 mx-auto w-full max-w-md text-center lg:order-1 lg:mx-0 lg:max-w-lg lg:justify-self-end lg:text-left">
              <div className="inline-flex flex-col items-center gap-6 lg:items-start">
                <div className="relative">
                  <div className="pointer-events-none absolute -inset-6 rounded-full bg-crm-primary/20 blur-2xl" />
                  <img
                    src="/favicon.svg"
                    alt={`${APP_NAME} bank logo`}
                    className="relative h-28 w-28 rounded-[1.6rem] border border-crm-border/60 bg-crm-surface/70 p-2 shadow-[0_16px_34px_rgba(0,0,0,0.38)] sm:h-36 sm:w-36 lg:h-40 lg:w-40"
                  />
                </div>

                <div className="space-y-4">
                  <h1 id="login-page-title" className="text-3xl font-semibold leading-tight text-white sm:text-4xl">
                    Scrooge Client Management System
                  </h1>
                  <p
                    id="login-page-subtitle"
                    className="mx-auto max-w-md text-base leading-relaxed text-crm-textMuted/95 lg:mx-0 lg:text-lg"
                  >
                    Client, account, and operations workspace.
                  </p>
                </div>
              </div>

              <p className="mt-10 text-[11px] tracking-wide text-crm-textMuted/90">For internal personnel only.</p>
            </aside>

            <section className="order-1 w-full lg:order-2 lg:max-w-xl lg:justify-self-start" aria-label="Authentication">
              <div className="group relative mx-auto w-full lg:mx-0">
                <div className="pointer-events-none absolute -inset-1 rounded-3xl bg-crm-primary/20 opacity-65 blur-xl transition-opacity duration-300 group-hover:opacity-100 group-focus-within:opacity-100" />
                <div className="relative rounded-3xl border border-crm-border/80 bg-[linear-gradient(170deg,rgba(22,33,58,0.94)_0%,rgba(13,20,36,0.94)_70%,rgba(10,16,30,0.98)_100%)] p-6 shadow-[0_26px_52px_rgba(0,0,0,0.44)] backdrop-blur-sm transition-all duration-300 hover:border-crm-primary/45 focus-within:border-crm-primary/60 focus-within:shadow-[0_28px_58px_rgba(14,23,43,0.68)] sm:p-8 lg:p-9">
                  <header className="mb-8 space-y-3">
                    <p className="text-sm font-medium text-crm-text/90">{APP_NAME} CRM</p>
                    <h2 id="login-card-title" className="text-3xl font-semibold leading-tight text-white sm:text-[2.05rem]">
                      Sign in to continue
                    </h2>
                    <p id="login-card-description" className="text-sm leading-relaxed text-crm-textMuted/95">
                      Protected workspace for authorized staff.
                    </p>
                  </header>

                  <div className="space-y-4" aria-live="polite">
                    <Alert tone="danger" message={serverError} />
                    {isAuthDisabled ? (
                      <Alert
                        tone="warning"
                        title="Cognito setup required"
                        message="Cognito authentication is not enabled in the current frontend environment."
                      />
                    ) : null}

                    <Button
                      className="h-12 w-full rounded-lg border-crm-primary bg-crm-primary text-base font-semibold shadow-[0_10px_24px_rgba(18,56,94,0.52)] transition-all duration-200 hover:-translate-y-[1px] hover:bg-crm-primaryMuted hover:shadow-[0_16px_30px_rgba(19,66,115,0.56)] active:translate-y-0 active:scale-[0.995] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-crm-primary focus-visible:ring-offset-2 focus-visible:ring-offset-[#111a2d] disabled:transform-none disabled:shadow-none"
                      onClick={handleCognitoLogin}
                      loading={loading}
                      disabled={isAuthDisabled}
                      aria-label="Sign in with Cognito"
                      aria-describedby="login-card-description login-status"
                      aria-busy={loading}
                    >
                      {loading ? 'Signing in...' : 'Sign in with Cognito'}
                    </Button>

                    <p id="login-status" className="text-xs leading-relaxed text-crm-textMuted/90" role="status">
                      {loading ? 'Redirecting to secure Cognito sign-in...' : 'Use your authorized account to continue.'}
                    </p>
                  </div>
                </div>
              </div>
            </section>
          </section>
        </div>
      </main>
      {/* Scrooge Login: Enhanced UI END */}
    </div>
  );
}

export default LoginPage;
