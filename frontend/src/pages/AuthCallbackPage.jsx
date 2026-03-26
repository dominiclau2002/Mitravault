import { useEffect, useRef, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import Card from '../components/common/Card';
import Alert from '../components/feedback/Alert';
import Spinner from '../components/feedback/Spinner';
import { DASHBOARD_PATHS } from '../config/roles';
import useAuth from '../hooks/useAuth';

function AuthCallbackPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const { completeCognitoLogin, isAuthenticated, role } = useAuth();
  const [error, setError] = useState('');
  const [exchangeDone, setExchangeDone] = useState(false);
  const attempted = useRef(false);

  // Step 1: exchange the authorization code for tokens
  useEffect(() => {
    if (attempted.current) return;
    attempted.current = true;

    const oauthError = searchParams.get('error');
    const oauthErrorDescription = searchParams.get('error_description');
    const code = searchParams.get('code');
    const state = searchParams.get('state');

    console.log('[AuthCallback] Step1 start', { oauthError, code: !!code, state: !!state });

    if (oauthError) {
      console.error('[AuthCallback] OAuth error from Cognito:', oauthError, oauthErrorDescription);
      setError(oauthErrorDescription || oauthError);
      return;
    }

    if (!code || !state) {
      console.error('[AuthCallback] Missing code or state in URL');
      setError('Missing OAuth callback parameters.');
      return;
    }

    completeCognitoLogin(code, state)
      .then((user) => {
        console.log('[AuthCallback] Exchange done, user:', user);
        setExchangeDone(true);
      })
      .catch((err) => {
        console.error('[AuthCallback] Exchange failed:', err);
        setError(err?.message || 'Unable to complete sign in.');
      });
  }, [completeCognitoLogin, searchParams]);

  // Step 2: navigate once the auth state has settled in the context
  useEffect(() => {
    console.log('[AuthCallback] Step2 check', { exchangeDone, isAuthenticated, role });
    if (exchangeDone && isAuthenticated && role) {
      console.log('[AuthCallback] Navigating to', DASHBOARD_PATHS[role]);
      navigate(DASHBOARD_PATHS[role] || '/login', { replace: true });
    } else if (exchangeDone && isAuthenticated && !role) {
      console.error('[AuthCallback] Authenticated but role is missing:', role);
      navigate('/login', { replace: true });
    }
  }, [exchangeDone, isAuthenticated, role, navigate]);

  return (
    <div className="flex min-h-screen items-center justify-center bg-crm-bg px-4">
      <Card className="w-full max-w-md" title="Signing you in" subtitle="Completing OAuth callback.">
        <div className="space-y-3">
          <div className="flex justify-center">
            <Spinner />
          </div>
          <Alert tone="danger" message={error} />
        </div>
      </Card>
    </div>
  );
}

export default AuthCallbackPage;
