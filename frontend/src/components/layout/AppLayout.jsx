import { useState } from 'react';
import Breadcrumb from './Breadcrumb';
import Navbar from './Navbar';
import Sidebar from './Sidebar';

function AppLayout({ user, onLogout, children }) {
  const [isSidebarOpen, setSidebarOpen] = useState(false);

  return (
    <div className="min-h-screen bg-crm-bg text-crm-text">
      <Navbar
        user={user}
        onLogout={onLogout}
        onToggleSidebar={() => setSidebarOpen((prev) => !prev)}
      />

      <div className="mx-auto flex w-full max-w-[1600px]">
        <Sidebar
          user={user}
          role={user?.role}
          open={isSidebarOpen}
          onNavigate={() => setSidebarOpen(false)}
          onLogout={onLogout}
        />
        <main className="min-h-[calc(100vh-56px)] flex-1">
          <Breadcrumb />
          {children}
        </main>
      </div>
    </div>
  );
}

export default AppLayout;
