import { useState } from 'react';
import Breadcrumb from './Breadcrumb';
import Navbar from './Navbar';
import Sidebar from './Sidebar';

function AppLayout({ user, onLogout, children }) {
  const [isSidebarOpen, setSidebarOpen] = useState(false);

  return (
    <div className="h-screen overflow-hidden bg-crm-bg text-crm-text">
      <Navbar
        user={user}
        onLogout={onLogout}
        onToggleSidebar={() => setSidebarOpen((prev) => !prev)}
      />

      <div className="flex h-[calc(100vh-56px)]">
        <Sidebar
          user={user}
          role={user?.role}
          open={isSidebarOpen}
          onNavigate={() => setSidebarOpen(false)}
          onLogout={onLogout}
        />
        <main className="min-w-0 flex-1 overflow-y-auto overflow-x-hidden">
          <Breadcrumb />
          {children}
        </main>
      </div>
    </div>
  );
}

export default AppLayout;
