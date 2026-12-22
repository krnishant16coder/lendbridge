import { Link } from 'react-router-dom';
import { Compass } from 'lucide-react';
import { useAuth } from '@/auth/AuthContext';
import { Button } from '@/components/ui';
import { ROLE_HOME } from '@/lib/constants';

export function NotFoundPage() {
  const { user } = useAuth();
  return (
    <div className="flex min-h-[70vh] flex-col items-center justify-center px-4 text-center">
      <div className="flex h-16 w-16 items-center justify-center rounded-2xl bg-brand-50 text-brand-600">
        <Compass className="h-8 w-8" aria-hidden />
      </div>
      <div className="mt-5 text-xs font-semibold uppercase tracking-wider text-brand-600">Error 404</div>
      <h1 className="mt-1 text-2xl font-bold tracking-tight text-slate-900">We couldn&apos;t find that page</h1>
      <p className="mt-2 max-w-md text-sm text-slate-500">
        The page may have been moved, or the link you followed is no longer valid. Use the button below to return to your workspace.
      </p>
      <div className="mt-6">
        <Link to={user ? ROLE_HOME[user.role] : '/login'}>
          <Button>{user ? 'Go to dashboard' : 'Go to sign in'}</Button>
        </Link>
      </div>
    </div>
  );
}
