import { useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import Card from '../components/common/Card';
import Button from '../components/common/Button';
import Alert from '../components/feedback/Alert';
import LoginForm from '../features/auth/LoginForm';
import useAuth from '../hooks/useAuth';
import { USE_COGNITO_AUTH } from '../config/env';
import { DASHBOARD_PATHS } from '../config/roles';
import { APP_NAME } from '../utils/constants';

function LoginPage() {
  const navigate = useNavigate();
  const { login } = useAuth();
  const [loading, setLoading] = useState(false);
  const [serverError, setServerError] = useState('');

  const subtitle = useMemo(
    () => 'Secure CRM workspace for customer profile and account operations.',
    []
  );

  const handleLogin = async ({ email, password }) => {
    setServerError('');
    setLoading(true);

    try {
      const user = await login(email, password);
      if (user) {
        navigate(DASHBOARD_PATHS[user.role] || '/login', { replace: true });
      }
    } catch (error) {
      setServerError(error.message || 'Unable to sign in.');
    } finally {
      setLoading(false);
    }
  };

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
    <div className="flex min-h-screen items-center justify-center bg-crm-bg px-4">
      <Card className="w-full max-w-md" title={APP_NAME} subtitle={subtitle}>
        {USE_COGNITO_AUTH ? (
          <div className="space-y-4">
            <Alert tone="danger" message={serverError} />
            <Button className="w-full" onClick={handleCognitoLogin} loading={loading}>
              Sign in with Cognito
            </Button>
          </div>
        ) : (
          <LoginForm onSubmit={handleLogin} loading={loading} />
        )}
      </Card>
    </div>
  );
}

export default LoginPage;
