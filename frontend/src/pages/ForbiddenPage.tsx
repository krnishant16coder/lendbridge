import { Link } from 'react-router-dom';
import { ArrowLeft, ShieldAlert } from 'lucide-react';
import { useAuth } from '@/auth/AuthContext';
import { Button } from '@/components/ui';
import { ROLE_HOME } from '@/lib/constants';

export function ForbiddenPage() {
  const { user } = useAuth();
  return (
    <div className="flex min-h-[70vh] flex-col items-center justify-center px-4 text-center">
      <div className="flex h-16 w-16 items-center justify-center rounded-2xl bg-rose-50 text-rose-600">
        <ShieldAlert className="h-8 w-8" aria-hidden />
      </div>
      <div className="mt-5 text-xs font-semibold uppercase tracking-wider text-rose-500">Error 403</div>
      <h1 className="mt-1 text-2xl font-bold tracking-tight text-slate-900">You do not have access to this area</h1>
      <p className="mt-2 max-w-md text-sm text-slate-500">
        This page belongs to a different workspace role. Your account only has permission to view the sections assigned to your role.
      </p>
      <div className="mt-6 flex flex-wrap justify-center gap-3">
        <Link to={user ? ROLE_HOME[user.role] : '/login'}>
          <Button icon={ArrowLeft}>Back to my dashboard</Button>
        </Link>
      </div>
    </div>
  );
}
