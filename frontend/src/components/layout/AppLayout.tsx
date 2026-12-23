import { useEffect, useMemo, useState, type ComponentType } from 'react';
import { NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  ArrowDownToLine,
  ArrowUpFromLine,
  Bell,
  CalendarClock,
  CircleDollarSign,
  FileBarChart,
  FileText,
  HandCoins,
  IdCard,
  Landmark,
  LayoutDashboard,
  LogOut,
  MailPlus,
  Menu,
  ReceiptText,
  ScrollText,
  Settings,
  ShieldCheck,
  UserRound,
  Users,
  X,
} from 'lucide-react';
import { useAuth } from '@/auth/AuthContext';
import { api } from '@/lib/api';
import { cn } from '@/lib/cn';
import { initials, titleCase } from '@/lib/format';
import { ROLE_LABEL } from '@/lib/constants';
import { ConfirmDialog } from '@/components/ui';
import type { Role } from '@/types/api';

interface NavItem {
  to: string;
  label: string;
  icon: ComponentType<{ className?: string }>;
  end?: boolean;
}

interface NavGroup {
  title: string;
  items: NavItem[];
}

const NAV: Record<Role, NavGroup[]> = {
  ADMIN: [
    {
      title: 'Overview',
      items: [{ to: '/admin', label: 'Dashboard', icon: LayoutDashboard, end: true }],
    },
    {
      title: 'Administration',
      items: [
        { to: '/admin/users', label: 'Users', icon: Users },
        { to: '/admin/invitations', label: 'Invitations', icon: MailPlus },
        { to: '/admin/kyc', label: 'KYC Review', icon: ShieldCheck },
      ],
    },
    {
      title: 'Provider Ledger',
      items: [
        { to: '/admin/funds-received', label: 'Funds Received', icon: ArrowDownToLine },
        { to: '/admin/provider-payments', label: 'Provider Payments', icon: HandCoins },
      ],
    },
    {
      title: 'Recipient Ledger',
      items: [
        { to: '/admin/funds-disbursed', label: 'Funds Disbursed', icon: ArrowUpFromLine },
        { to: '/admin/recipient-payments', label: 'Recipient Payments', icon: CircleDollarSign },
      ],
    },
    {
      title: 'Insights & Control',
      items: [
        { to: '/admin/schedules', label: 'Due Schedules', icon: CalendarClock },
        { to: '/admin/reports', label: 'Reports', icon: FileBarChart },
        { to: '/admin/audit', label: 'Audit Logs', icon: ScrollText },
        { to: '/admin/settings', label: 'Settings', icon: Settings },
      ],
    },
  ],
  FUNDS_PROVIDER: [
    {
      title: 'Overview',
      items: [{ to: '/provider', label: 'Dashboard', icon: LayoutDashboard, end: true }],
    },
    {
      title: 'Provider Ledger',
      items: [
        { to: '/provider/funds', label: 'Funds Received', icon: ArrowDownToLine },
        { to: '/provider/schedule', label: 'Due Schedule', icon: CalendarClock },
        { to: '/provider/payments', label: 'Payments Received', icon: HandCoins },
        { to: '/provider/statement', label: 'Account Statement', icon: FileText },
      ],
    },
    {
      title: 'Account',
      items: [
        { to: '/notifications', label: 'Notifications', icon: Bell },
        { to: '/kyc', label: 'KYC Verification', icon: IdCard },
        { to: '/profile', label: 'Profile', icon: UserRound },
      ],
    },
  ],
  FUNDS_RECIPIENT: [
    {
      title: 'Overview',
      items: [{ to: '/recipient', label: 'Dashboard', icon: LayoutDashboard, end: true }],
    },
    {
      title: 'Recipient Ledger',
      items: [
        { to: '/recipient/disbursements', label: 'Funds Disbursed', icon: ArrowUpFromLine },
        { to: '/recipient/schedule', label: 'Due Schedule', icon: CalendarClock },
        { to: '/recipient/payments', label: 'My Payments', icon: ReceiptText },
        { to: '/recipient/statement', label: 'Account Statement', icon: FileText },
      ],
    },
    {
      title: 'Account',
      items: [
        { to: '/notifications', label: 'Notifications', icon: Bell },
        { to: '/kyc', label: 'KYC Verification', icon: IdCard },
        { to: '/profile', label: 'Profile', icon: UserRound },
      ],
    },
  ],
};

export function BrandMark({ compact = false }: { compact?: boolean }) {
  return (
    <div className="flex items-center gap-2.5">
      <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-gradient-to-br from-brand-500 to-brand-700 text-white shadow-lg shadow-brand-900/40">
        <Landmark className="h-[18px] w-[18px]" aria-hidden />
      </div>
      {!compact ? (
        <div className="leading-tight">
          <div className="text-[15px] font-bold tracking-tight text-white">LendBridge</div>
          <div className="text-[10px] font-medium uppercase tracking-[0.16em] text-slate-400">Finance Records</div>
        </div>
      ) : null}
    </div>
  );
}

export function AppLayout() {
  const { user, logout } = useAuth();
  const location = useLocation();
  const navigate = useNavigate();
  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [menuOpen, setMenuOpen] = useState(false);
  const [logoutOpen, setLogoutOpen] = useState(false);
  const [loggingOut, setLoggingOut] = useState(false);

  const groups = user ? NAV[user.role] : [];

  const unreadQuery = useQuery({
    queryKey: ['notifications', 'unread-count'],
    queryFn: async () => (await api.get<{ count: number }>('/notifications/unread-count')).data.count,
    refetchInterval: 45000,
    enabled: Boolean(user),
  });
  const unread = unreadQuery.data ?? 0;

  const currentLabel = useMemo(() => {
    const all = groups.flatMap((group) => group.items);
    const path = location.pathname;
    const match = all
      .filter((item) => (item.end ? path === item.to : path === item.to || path.startsWith(`${item.to}/`)))
      .sort((a, b) => b.to.length - a.to.length)[0];
    if (match) return match.label;
    if (path === '/notifications') return 'Notifications';
    if (path === '/kyc') return 'KYC Verification';
    if (path === '/profile') return 'Profile';
    return 'LendBridge';
  }, [groups, location.pathname]);

  useEffect(() => {
    setSidebarOpen(false);
    setMenuOpen(false);
  }, [location.pathname]);

  const requestLogout = () => {
    setMenuOpen(false);
    setLogoutOpen(true);
  };

  const handleLogout = async () => {
    setLoggingOut(true);
    try {
      await logout();
      setLogoutOpen(false);
      navigate('/login', { replace: true });
    } finally {
      setLoggingOut(false);
    }
  };

  if (!user) return null;

  return (
    <div className="min-h-screen bg-slate-50">
      {/* Mobile overlay */}
      {sidebarOpen ? (
        <div
          className="fixed inset-0 z-30 bg-slate-900/60 backdrop-blur-sm lg:hidden"
          onClick={() => setSidebarOpen(false)}
          role="presentation"
        />
      ) : null}

      {/* Sidebar */}
      <aside
        className={cn(
          'fixed inset-y-0 left-0 z-40 flex w-[268px] flex-col bg-gradient-to-b from-navy-950 via-navy-900 to-navy-950 text-slate-300 transition-transform duration-200 lg:translate-x-0',
          sidebarOpen ? 'translate-x-0' : '-translate-x-full',
        )}
      >
        <div className="flex h-16 items-center justify-between border-b border-white/5 px-5">
          <BrandMark />
          <button
            type="button"
            className="rounded-lg p-1.5 text-slate-400 hover:bg-white/5 hover:text-white lg:hidden"
            onClick={() => setSidebarOpen(false)}
            aria-label="Close navigation"
          >
            <X className="h-5 w-5" />
          </button>
        </div>

        <nav className="flex-1 space-y-6 overflow-y-auto px-3 py-5" aria-label="Main navigation">
          {groups.map((group) => (
            <div key={group.title}>
              <div className="mb-2 px-3 text-[10px] font-semibold uppercase tracking-[0.14em] text-slate-500">{group.title}</div>
              <div className="space-y-0.5">
                {group.items.map((item) => {
                  const Icon = item.icon;
                  return (
                    <NavLink
                      key={item.to}
                      to={item.to}
                      end={item.end}
                      className={({ isActive }) =>
                        cn(
                          'group flex items-center gap-3 rounded-lg px-3 py-2 text-[13px] font-medium transition',
                          isActive
                            ? 'bg-gradient-to-r from-brand-600/35 to-brand-500/5 text-white shadow-sm ring-1 ring-inset ring-white/10'
                            : 'text-slate-400 hover:bg-white/5 hover:text-slate-100',
                        )
                      }
                    >
                      {({ isActive }) => (
                        <>
                          <Icon className={cn('h-[17px] w-[17px] shrink-0 transition', isActive ? 'text-brand-300' : 'text-slate-500 group-hover:text-slate-300')} />
                          <span className="truncate">{item.label}</span>
                          {item.to === '/notifications' && unread > 0 ? (
                            <span className="ml-auto rounded-full bg-brand-500 px-1.5 py-0.5 text-[10px] font-bold text-white">{unread > 99 ? '99+' : unread}</span>
                          ) : null}
                        </>
                      )}
                    </NavLink>
                  );
                })}
              </div>
            </div>
          ))}
        </nav>

        <div className="border-t border-white/5 p-3">
          <div className="flex items-center gap-3 rounded-xl bg-white/5 px-3 py-2.5">
            <div className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-gradient-to-br from-brand-400 to-brand-600 text-xs font-bold text-white">
              {initials(user.fullName)}
            </div>
            <div className="min-w-0 flex-1">
              <div className="truncate text-[13px] font-semibold text-white">{user.fullName}</div>
              <div className="truncate text-[11px] text-slate-400">{ROLE_LABEL[user.role]}</div>
            </div>
          </div>
          <button
            type="button"
            onClick={requestLogout}
            className="mt-2 flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-[13px] font-medium text-slate-400 transition hover:bg-white/5 hover:text-white focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-brand-400"
          >
            <LogOut className="h-4 w-4" aria-hidden />
            Logout
          </button>
        </div>
      </aside>

      {/* Main column */}
      <div className="flex min-h-screen flex-col lg:pl-[268px]">
        <header className="sticky top-0 z-20 flex h-16 items-center justify-between gap-4 border-b border-slate-200/80 bg-white/85 px-4 backdrop-blur sm:px-6 lg:px-8">
          <div className="flex min-w-0 items-center gap-3">
            <button
              type="button"
              className="rounded-lg p-2 text-slate-600 hover:bg-slate-100 lg:hidden"
              onClick={() => setSidebarOpen(true)}
              aria-label="Open navigation"
            >
              <Menu className="h-5 w-5" />
            </button>
            <div className="min-w-0">
              <div className="truncate text-sm font-semibold text-slate-900">{currentLabel}</div>
              <div className="hidden text-[11px] text-slate-500 sm:block">
                {ROLE_LABEL[user.role]} workspace
              </div>
            </div>
          </div>

          <div className="flex items-center gap-1.5 sm:gap-2.5">
            <NavLink
              to="/notifications"
              className="relative rounded-lg p-2 text-slate-500 transition hover:bg-slate-100 hover:text-slate-800"
              aria-label={`Notifications${unread > 0 ? ` (${unread} unread)` : ''}`}
            >
              <Bell className="h-5 w-5" />
              {unread > 0 ? (
                <span className="absolute -right-0.5 -top-0.5 flex h-[18px] min-w-[18px] items-center justify-center rounded-full bg-rose-500 px-1 text-[10px] font-bold text-white ring-2 ring-white">
                  {unread > 99 ? '99+' : unread}
                </span>
              ) : null}
            </NavLink>

            <div className="relative">
              <button
                type="button"
                onClick={() => setMenuOpen((open) => !open)}
                className="flex items-center gap-2.5 rounded-full py-1 pl-1 pr-2 transition hover:bg-slate-100"
                aria-haspopup="menu"
                aria-expanded={menuOpen}
              >
                <span className="flex h-8 w-8 items-center justify-center rounded-full bg-gradient-to-br from-brand-500 to-brand-700 text-xs font-bold text-white">
                  {initials(user.fullName)}
                </span>
                <span className="hidden text-left sm:block">
                  <span className="block max-w-[160px] truncate text-[13px] font-semibold leading-tight text-slate-800">{user.fullName}</span>
                  <span className="block text-[11px] leading-tight text-slate-500">{titleCase(user.role.replace('FUNDS_', ''))}</span>
                </span>
              </button>
              {menuOpen ? (
                <>
                  <div className="fixed inset-0 z-30" onClick={() => setMenuOpen(false)} role="presentation" />
                  <div
                    className="absolute right-0 z-40 mt-2 w-60 animate-fade-in rounded-xl border border-slate-200 bg-white p-1.5 shadow-lift"
                    role="menu"
                  >
                    <div className="border-b border-slate-100 px-3 py-2">
                      <div className="truncate text-sm font-semibold text-slate-800">{user.fullName}</div>
                      <div className="truncate text-xs text-slate-500">{user.email}</div>
                    </div>
                    <button
                      type="button"
                      role="menuitem"
                      className="mt-1 flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-sm text-slate-700 hover:bg-slate-50"
                      onClick={() => {
                        setMenuOpen(false);
                        navigate('/profile');
                      }}
                    >
                      <UserRound className="h-4 w-4 text-slate-400" /> My profile
                    </button>
                    {user.role !== 'ADMIN' ? (
                      <button
                        type="button"
                        role="menuitem"
                        className="flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-sm text-slate-700 hover:bg-slate-50"
                        onClick={() => {
                          setMenuOpen(false);
                          navigate('/kyc');
                        }}
                      >
                        <IdCard className="h-4 w-4 text-slate-400" /> KYC verification
                      </button>
                    ) : null}
                    <button
                      type="button"
                      role="menuitem"
                      className="flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-sm text-rose-600 hover:bg-rose-50"
                      onClick={requestLogout}
                    >
                      <LogOut className="h-4 w-4" /> Logout
                    </button>
                  </div>
                </>
              ) : null}
            </div>
          </div>
        </header>

        <main className="flex-1">
          <div className="mx-auto w-full max-w-[1440px] px-4 py-6 sm:px-6 lg:px-8 lg:py-8">
            <Outlet />
          </div>
        </main>
      </div>

      <ConfirmDialog
        open={logoutOpen}
        title="Logout?"
        tone="danger"
        confirmLabel="Logout"
        cancelLabel="Stay signed in"
        loading={loggingOut}
        onClose={() => {
          if (!loggingOut) setLogoutOpen(false);
        }}
        onConfirm={() => {
          void handleLogout();
        }}
        message={
          <>
            You are signed in as <span className="font-semibold text-slate-800">{user.fullName}</span> ({user.email}). You will need to sign in
            again to access LendBridge.
          </>
        }
      />
    </div>
  );
}
