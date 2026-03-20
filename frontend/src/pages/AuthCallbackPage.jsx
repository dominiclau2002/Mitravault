import { useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import Card from '../components/common/Card';
import Alert from '../components/feedback/Alert';
import Spinner from '../components/feedback/Spinner';
import { DASHBOARD_PATHS } from '../config/roles';
import useAuth from '../hooks/useAuth';

let callbackInFlight = null;

function AuthCallbackPage() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const { completeCognitoLogin } = useAuth();
  const [error, setError] = useState('');

  useEffect(() => {
    const run = async () => {
      const oauthError = searchParams.get('error');
      const oauthErrorDescription = searchParams.get('error_description');
      const code = searchParams.get('code');
      const state = searchParams.get('state');

      if (oauthError) {
        setError(oauthErrorDescription || oauthError);
        return;
      }

      if (!code || !state) {
        setError('Missing OAuth callback parameters.');
        return;
      }

      try {
        if (!callbackInFlight) {
          callbackInFlight = completeCognitoLogin(code, state).finally(() => {
            callbackInFlight = null;
          });
        }

        const user = await callbackInFlight;
        navigate(DASHBOARD_PATHS[user.role] || '/login', { replace: true });
      } catch (authError) {
        setError(authError.message || 'Unable to complete sign in.');
      }
    };

    run();
  }, [completeCognitoLogin, navigate, searchParams]);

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
