import { Navigate } from 'react-router-dom';
import useAuth from '../../hooks/useAuth';
import { DASHBOARD_PATHS } from '../../config/roles';

function RequireRole({ allowedRoles, children }) {
  const { role } = useAuth();

  if (!allowedRoles.includes(role)) {
    return <Navigate to={DASHBOARD_PATHS[role] || '/login'} replace />;
  }

  return children;
}

export default RequireRole;
