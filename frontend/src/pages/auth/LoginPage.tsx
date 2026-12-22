import { useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Eye, EyeOff, LogIn } from 'lucide-react';
import { AuthShell } from '@/pages/auth/AuthShell';
import { Alert, Button, Field, Input } from '@/components/ui';
import { useAuth } from '@/auth/AuthContext';
import { errorMessage } from '@/lib/errors';
import { EMAIL_REGEX, ROLE_HOME } from '@/lib/constants';

const schema = z.object({
  email: z.string().trim().min(1, 'Email is required').regex(EMAIL_REGEX, 'Enter a valid email address'),
  password: z.string().min(1, 'Password is required'),
});

type FormValues = z.infer<typeof schema>;

export function LoginPage() {
  const { login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [serverError, setServerError] = useState<string | null>(null);
  const [showPassword, setShowPassword] = useState(false);

  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: { email: '', password: '' } });

  const onSubmit = async (values: FormValues) => {
    setServerError(null);
    try {
      const user = await login(values);
      const home = ROLE_HOME[user.role];
      const from = (location.state as { from?: string } | null)?.from;
      const target = from && (from === home || from.startsWith(`${home}/`)) ? from : home;
      navigate(target, { replace: true });
    } catch (error) {
      setServerError(errorMessage(error, 'Unable to sign in. Please try again.'));
    }
  };

  return (
    <AuthShell
      title="Welcome back"
      subtitle="Sign in to manage and review financial records in your workspace."
      footer={
        <span>
          Accounts are invitation-only. Ask your LendBridge administrator for an invitation link if you need access.
        </span>
      }
    >
      <form onSubmit={handleSubmit(onSubmit)} className="space-y-5" noValidate>
        {serverError ? <Alert variant="danger" title="Sign-in failed">{serverError}</Alert> : null}
        <Field label="Email address" htmlFor="email" error={errors.email?.message} required>
          <Input id="email" type="email" autoComplete="email" placeholder="you@organisation.com" invalid={Boolean(errors.email)} {...register('email')} />
        </Field>
        <Field label="Password" htmlFor="password" error={errors.password?.message} required>
          <div className="relative">
            <Input
              id="password"
              type={showPassword ? 'text' : 'password'}
              autoComplete="current-password"
              placeholder="Enter your password"
              invalid={Boolean(errors.password)}
              className="pr-11"
              {...register('password')}
            />
            <button
              type="button"
              onClick={() => setShowPassword((value) => !value)}
              className="absolute inset-y-0 right-0 flex w-10 items-center justify-center text-slate-400 hover:text-slate-600"
              aria-label={showPassword ? 'Hide password' : 'Show password'}
            >
              {showPassword ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
            </button>
          </div>
        </Field>
        <div className="flex justify-end">
          <Link to="/forgot-password" className="text-sm font-medium text-brand-600 hover:text-brand-700">
            Forgot password?
          </Link>
        </div>
        <Button type="submit" size="lg" className="w-full" loading={isSubmitting} icon={LogIn}>
          {isSubmitting ? 'Signing in…' : 'Sign in'}
        </Button>
      </form>
    </AuthShell>
  );
}
