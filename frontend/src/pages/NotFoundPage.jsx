import { Link } from 'react-router-dom';
import Card from '../components/common/Card';
import Button from '../components/common/Button';
import useAuth from '../hooks/useAuth';
import { DASHBOARD_PATHS } from '../config/roles';

function NotFoundPage() {
  const { role, isAuthenticated } = useAuth();

  const fallbackPath = isAuthenticated ? DASHBOARD_PATHS[role] || '/login' : '/login';

  return (
    <div className="flex min-h-screen items-center justify-center bg-crm-bg px-4">
      <Card className="w-full max-w-md" title="404" subtitle="The page you requested does not exist.">
        <p className="mb-6 text-sm text-crm-textMuted">
          Check the URL or return to your dashboard.
        </p>
        <Link to={fallbackPath}>
          <Button className="w-full">Back to Dashboard</Button>
        </Link>
      </Card>
    </div>
  );
}

export default NotFoundPage;
