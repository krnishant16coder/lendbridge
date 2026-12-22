import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { ArrowLeft, MailCheck, Send } from 'lucide-react';
import { AuthShell } from '@/pages/auth/AuthShell';
import { Alert, Button, Field, Input } from '@/components/ui';
import { api } from '@/lib/api';
import { errorMessage } from '@/lib/errors';
import { EMAIL_REGEX } from '@/lib/constants';
import type { MessageResponse } from '@/types/api';

const schema = z.object({
  email: z.string().trim().min(1, 'Email is required').regex(EMAIL_REGEX, 'Enter a valid email address'),
});

type FormValues = z.infer<typeof schema>;

export function ForgotPasswordPage() {
  const [sent, setSent] = useState<string | null>(null);
  const [serverError, setServerError] = useState<string | null>(null);
  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: { email: '' } });

  const onSubmit = async (values: FormValues) => {
    setServerError(null);
    try {
      const { data } = await api.post<MessageResponse>('/auth/forgot-password', values);
      setSent(data.message);
    } catch (error) {
      setServerError(errorMessage(error, 'Unable to submit the request. Please try again.'));
    }
  };

  return (
    <AuthShell
      title="Reset your password"
      subtitle="Enter the email address linked to your account and we will send password reset instructions."
      footer={
        <Link to="/login" className="inline-flex items-center gap-1.5 font-medium text-brand-600 hover:text-brand-700">
          <ArrowLeft className="h-4 w-4" /> Back to sign in
        </Link>
      }
    >
      {sent ? (
        <div className="space-y-5">
          <div className="flex justify-center">
            <div className="flex h-14 w-14 items-center justify-center rounded-2xl bg-emerald-50 text-emerald-600">
              <MailCheck className="h-7 w-7" aria-hidden />
            </div>
          </div>
          <Alert variant="success" title="Check your inbox">{sent}</Alert>
          <p className="text-center text-sm text-slate-500">
            The reset link is time-limited and can be used only once. If email delivery is disabled in this environment, ask your administrator for the reset link.
          </p>
        </div>
      ) : (
        <form onSubmit={handleSubmit(onSubmit)} className="space-y-5" noValidate>
          {serverError ? <Alert variant="danger">{serverError}</Alert> : null}
          <Field label="Email address" htmlFor="email" error={errors.email?.message} required>
            <Input id="email" type="email" autoComplete="email" placeholder="you@organisation.com" invalid={Boolean(errors.email)} {...register('email')} />
          </Field>
          <Button type="submit" size="lg" className="w-full" loading={isSubmitting} icon={Send}>
            Send reset instructions
          </Button>
        </form>
      )}
    </AuthShell>
  );
}
