import { Navigate, Route, Routes } from 'react-router-dom';
import { Layout } from './components/Layout';
import { GuestOnly, RequireAuth, RequireRole } from './components/RouteGuards';
import { Empty } from './components/ui';
import { AccountPage } from './pages/AccountPage';
import { AdminPage } from './pages/AdminPage';
import { AuthPage } from './pages/AuthPage';
import { DashboardPage } from './pages/DashboardPage';
import { SendPage } from './pages/SendPage';

export function App() {
  return (
    <Routes>
      <Route element={<GuestOnly />}>
        <Route path="/login" element={<AuthPage mode="login" />} />
        <Route path="/register" element={<AuthPage mode="register" />} />
      </Route>

      <Route element={<RequireAuth />}>
        <Route element={<Layout />}>
          <Route element={<RequireRole role="CUSTOMER" />}>
            <Route index element={<DashboardPage />} />
            <Route path="accounts/:id" element={<AccountPage />} />
            <Route path="send" element={<SendPage />} />
          </Route>
          <Route element={<RequireRole role="ADMIN" />}>
            <Route path="admin" element={<AdminPage />} />
          </Route>
          <Route path="*" element={<Empty title="Page not found">That page doesn't exist.</Empty>} />
        </Route>
      </Route>

      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
