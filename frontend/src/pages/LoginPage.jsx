import { useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import Card from '../components/common/Card';
import LoginForm from '../features/auth/LoginForm';
import useAuth from '../hooks/useAuth';
import { DASHBOARD_PATHS } from '../config/roles';
import { APP_NAME } from '../utils/constants';

function LoginPage() {
  const navigate = useNavigate();
  const { login } = useAuth();
  const [loading, setLoading] = useState(false);

  const subtitle = useMemo(
    () => 'Secure CRM workspace for customer profile and account operations.',
    []
  );

  const handleLogin = async ({ email, password }) => {
    setLoading(true);

    try {
      const user = await login(email, password);
      navigate(DASHBOARD_PATHS[user.role] || '/login', { replace: true });
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="flex min-h-screen items-center justify-center bg-crm-bg px-4">
      <Card className="w-full max-w-md" title={APP_NAME} subtitle={subtitle}>
        <LoginForm onSubmit={handleLogin} loading={loading} />
      </Card>
    </div>
  );
}

export default LoginPage;
