import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { CheckCircle2, KeyRound, XCircle } from 'lucide-react';
import { AuthShell } from '@/pages/auth/AuthShell';
import { Alert, Button, Field, Input } from '@/components/ui';
import { PasswordChecklist } from '@/pages/auth/PasswordChecklist';
import { api } from '@/lib/api';
import { errorMessage } from '@/lib/errors';
import { passwordSatisfiesPolicy } from '@/lib/constants';
import type { MessageResponse } from '@/types/api';

const schema = z
  .object({
    password: z.string().min(1, 'Password is required').max(100, 'Password must be at most 100 characters'),
    confirmPassword: z.string().min(1, 'Please confirm the password'),
  })
  .refine((values) => passwordSatisfiesPolicy(values.password), {
    path: ['password'],
    message: 'Password does not meet all the password policy requirements.',
  })
  .refine((values) => values.password === values.confirmPassword, {
    path: ['confirmPassword'],
    message: 'Passwords do not match.',
  });

type FormValues = z.infer<typeof schema>;

export function ResetPasswordPage() {
  const [searchParams] = useSearchParams();
  const token = searchParams.get('token') ?? '';
  const [done, setDone] = useState<string | null>(null);
  const [serverError, setServerError] = useState<string | null>(null);

  const {
    register,
    handleSubmit,
    watch,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: { password: '', confirmPassword: '' } });

  const password = watch('password');

  const onSubmit = async (values: FormValues) => {
    setServerError(null);
    try {
      const { data } = await api.post<MessageResponse>('/auth/reset-password', { token, password: values.password });
      setDone(data.message);
    } catch (error) {
      setServerError(errorMessage(error, 'Unable to reset the password. The link may have expired.'));
    }
  };

  if (!token) {
    return (
      <AuthShell title="Invalid reset link" subtitle="This password reset link is missing its token.">
        <Alert variant="danger" title="Link not valid">
          Request a new password reset email from the sign-in page.
        </Alert>
        <Link to="/forgot-password" className="mt-5 block">
          <Button className="w-full" size="lg">Request a new reset link</Button>
        </Link>
      </AuthShell>
    );
  }

  if (done) {
    return (
      <AuthShell title="Password updated" subtitle="Your password has been changed successfully.">
        <div className="space-y-5">
          <div className="flex justify-center">
            <div className="flex h-14 w-14 items-center justify-center rounded-2xl bg-emerald-50 text-emerald-600">
              <CheckCircle2 className="h-7 w-7" aria-hidden />
            </div>
          </div>
          <Alert variant="success">{done}</Alert>
          <Link to="/login" className="block">
            <Button className="w-full" size="lg">Go to sign in</Button>
          </Link>
        </div>
      </AuthShell>
    );
  }

  return (
    <AuthShell
      title="Choose a new password"
      subtitle="Your new password must satisfy the LendBridge password policy."
      footer={
        <Link to="/login" className="font-medium text-brand-600 hover:text-brand-700">
          Back to sign in
        </Link>
      }
    >
      <form onSubmit={handleSubmit(onSubmit)} className="space-y-5" noValidate>
        {serverError ? (
          <Alert variant="danger" title="Reset failed">
            <span className="inline-flex items-start gap-1.5">
              <XCircle className="mt-0.5 hidden h-4 w-4" aria-hidden />
              {serverError}
            </span>
          </Alert>
        ) : null}
        <Field label="New password" htmlFor="password" error={errors.password?.message} required>
          <Input id="password" type="password" autoComplete="new-password" invalid={Boolean(errors.password)} {...register('password')} />
        </Field>
        <PasswordChecklist password={password} />
        <Field label="Confirm new password" htmlFor="confirmPassword" error={errors.confirmPassword?.message} required>
          <Input id="confirmPassword" type="password" autoComplete="new-password" invalid={Boolean(errors.confirmPassword)} {...register('confirmPassword')} />
        </Field>
        <Button type="submit" size="lg" className="w-full" loading={isSubmitting} icon={KeyRound}>
          Reset password
        </Button>
      </form>
    </AuthShell>
  );
}
