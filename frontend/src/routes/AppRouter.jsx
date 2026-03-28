import { BrowserRouter, Navigate, Outlet, Route, Routes, useLocation } from 'react-router-dom';
import AppLayout from '../components/layout/AppLayout';
import AdminLayout from '../components/layout/AdminLayout';
import Spinner from '../components/feedback/Spinner';
import RequireAuth from '../features/auth/RequireAuth';
import RequireRole from '../features/auth/RequireRole';
import useAuth from '../hooks/useAuth';
import { ALLOWED_CLIENT_ROLES, DASHBOARD_PATHS, ROLES } from '../config/roles';
import LoginPage from '../pages/LoginPage';
import AuthCallbackPage from '../pages/AuthCallbackPage';
import AdminDashboardPage from '../pages/AdminDashboardPage';
import AdminUsersPage from '../pages/AdminUsersPage';
import AdminTransactionsPage from '../pages/AdminTransactionsPage';
import AdminSettingsPage from '../pages/AdminSettingsPage';
import AgentDashboardPage from '../pages/AgentDashboardPage';
import AgentManageClientsPage from '../pages/AgentManageClientsPage';
import ClientProfilePage from '../pages/ClientProfilePage';
import AccountDetailsPage from '../pages/AccountDetailsPage';
import TransactionsPage from '../pages/TransactionsPage';
import NotFoundPage from '../pages/NotFoundPage';
import ProfilePage from '../pages/ProfilePage';
import HelpPage from '../pages/HelpPage';

function RootRedirect() {
  const { isAuthenticated, role, loading } = useAuth();

  if (loading) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-crm-bg">
        <Spinner />
      </div>
    );
  }

  if (!isAuthenticated) {
    return <Navigate to="/login" replace />;
  }

  return <Navigate to={DASHBOARD_PATHS[role] || '/login'} replace />;
}

function LoginRoute() {
  const { isAuthenticated, role, loading } = useAuth();

  if (loading) {
    return (
      <div className="flex min-h-screen items-center justify-center bg-crm-bg">
        <Spinner />
      </div>
    );
  }

  if (isAuthenticated) {
    return <Navigate to={DASHBOARD_PATHS[role] || '/login'} replace />;
  }

  return <LoginPage />;
}

function ProtectedLayout() {
  const { user, logout } = useAuth();

  return (
    <AppLayout user={user} onLogout={logout}>
      <Outlet />
    </AppLayout>
  );
}

function LegacyTransactionsRoute() {
  const { role } = useAuth();
  const { search } = useLocation();

  if (role === ROLES.ROOT || role === ROLES.ADMIN) {
    return <Navigate to={`/admin/transactions${search}`} replace />;
  }

  return <TransactionsPage />;
}

function AppRouter() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/" element={<RootRedirect />} />
        <Route path="/login" element={<LoginRoute />} />
        <Route path="/logout" element={<Navigate to="/login" replace />} />
        <Route path="/auth/callback" element={<AuthCallbackPage />} />

        <Route
          element={
            <RequireAuth>
              <ProtectedLayout />
            </RequireAuth>
          }
        >
          <Route
            path="/admin"
            element={
              <RequireRole allowedRoles={[ROLES.ROOT, ROLES.ADMIN]}>
                <AdminLayout />
              </RequireRole>
            }
          >
            <Route index element={<AdminDashboardPage />} />
            <Route path="users" element={<AdminUsersPage />} />
            <Route path="accounts" element={<Navigate to="/admin/users" replace />} />
            <Route path="transactions" element={<AdminTransactionsPage />} />
            <Route path="settings" element={<AdminSettingsPage />} />
            <Route path="profile" element={<ProfilePage />} />
          </Route>

          <Route path="/profile" element={<ProfilePage />} />
          <Route path="/help" element={<HelpPage />} />

          <Route
            path="/agent"
            element={
              <RequireRole allowedRoles={[ROLES.AGENT]}>
                <AgentDashboardPage />
              </RequireRole>
            }
          />
          <Route
            path="/agent/clients"
            element={
              <RequireRole allowedRoles={[ROLES.AGENT]}>
                <AgentManageClientsPage />
              </RequireRole>
            }
          />
          <Route
            path="/clients/:clientId"
            element={
              <RequireRole allowedRoles={ALLOWED_CLIENT_ROLES}>
                <ClientProfilePage />
              </RequireRole>
            }
          />
          <Route
            path="/accounts/:accountId"
            element={
              <RequireRole allowedRoles={ALLOWED_CLIENT_ROLES}>
                <AccountDetailsPage />
              </RequireRole>
            }
          />
          <Route
            path="/transactions"
            element={
              <RequireRole allowedRoles={ALLOWED_CLIENT_ROLES}>
                <LegacyTransactionsRoute />
              </RequireRole>
            }
          />
        </Route>

        <Route path="*" element={<NotFoundPage />} />
      </Routes>
    </BrowserRouter>
  );
}

export default AppRouter;
