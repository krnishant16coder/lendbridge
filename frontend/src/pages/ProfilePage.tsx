import { useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Mail, Phone, Save, ShieldCheck } from 'lucide-react';
import { api } from '@/lib/api';
import { errorMessage } from '@/lib/errors';
import { formatDateTime, initials } from '@/lib/format';
import { PHONE_REGEX, ROLE_LABEL } from '@/lib/constants';
import { useAuth } from '@/auth/AuthContext';
import { Alert, Badge, Button, Card, CardHeader, DetailItem, Field, Input, PageHeader, StatusBadge } from '@/components/ui';
import { useToast } from '@/components/toast';
import type { UserResponse } from '@/types/api';

const schema = z.object({
  fullName: z.string().trim().min(1, 'Full name is required').max(150, 'Full name must be at most 150 characters'),
  phone: z
    .string()
    .trim()
    .refine((value) => value === '' || PHONE_REGEX.test(value), 'Phone must contain 7-20 digits and may include +, -, spaces or parentheses'),
});

type FormValues = z.infer<typeof schema>;

export function ProfilePage() {
  const { user, setUser } = useAuth();
  const toast = useToast();
  const queryClient = useQueryClient();
  const [serverError, setServerError] = useState<string | null>(null);

  const {
    register,
    handleSubmit,
    reset,
    formState: { errors, isDirty },
  } = useForm<FormValues>({
    resolver: zodResolver(schema),
    defaultValues: { fullName: user?.fullName ?? '', phone: user?.phone ?? '' },
  });

  useEffect(() => {
    if (user) reset({ fullName: user.fullName, phone: user.phone ?? '' });
  }, [user, reset]);

  const mutation = useMutation({
    mutationFn: async (values: FormValues) => {
      const { data } = await api.patch<UserResponse>('/users/me', {
        fullName: values.fullName.trim(),
        phone: values.phone.trim() || null,
      });
      return data;
    },
    onSuccess: (updated) => {
      setUser(updated);
      reset({ fullName: updated.fullName, phone: updated.phone ?? '' });
      queryClient.invalidateQueries({ queryKey: ['admin-users'] });
      toast.success('Profile updated', 'Your personal details have been saved.');
    },
    onError: (error) => setServerError(errorMessage(error, 'Unable to update your profile.')),
  });

  if (!user) return null;

  const onSubmit = (values: FormValues) => {
    setServerError(null);
    mutation.mutate(values);
  };

  return (
    <div className="mx-auto max-w-5xl">
      <PageHeader title="My profile" description="Review your account details and keep your contact information up to date." />

      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_320px]">
        <Card>
          <CardHeader title="Contact details" subtitle="Your name and phone number can be updated at any time." />
          <form onSubmit={handleSubmit(onSubmit)} className="space-y-5 p-5" noValidate>
            {serverError ? <Alert variant="danger">{serverError}</Alert> : null}
            <Field label="Full name" htmlFor="fullName" error={errors.fullName?.message} required>
              <Input id="fullName" autoComplete="name" invalid={Boolean(errors.fullName)} {...register('fullName')} />
            </Field>
            <Field label="Phone number" htmlFor="phone" error={errors.phone?.message} hint="Optional. 7-20 digits; may include +, -, spaces or parentheses.">
              <Input id="phone" autoComplete="tel" placeholder="+91 98765 43210" invalid={Boolean(errors.phone)} {...register('phone')} />
            </Field>
            <Field label="Email address" htmlFor="profile-email" hint="Your email is set by invitation and cannot be changed here.">
              <Input id="profile-email" value={user.email} disabled readOnly />
            </Field>
            <div className="flex justify-end gap-2 border-t border-slate-100 pt-4">
              <Button type="button" variant="outline" onClick={() => reset()} disabled={!isDirty || mutation.isPending}>
                Discard changes
              </Button>
              <Button type="submit" icon={Save} loading={mutation.isPending} disabled={!isDirty}>
                Save changes
              </Button>
            </div>
          </form>
        </Card>

        <div className="space-y-6">
          <Card>
            <div className="flex flex-col items-center px-5 pb-2 pt-6 text-center">
              <div className="flex h-20 w-20 items-center justify-center rounded-full bg-gradient-to-br from-brand-500 to-brand-700 text-2xl font-bold text-white shadow-lift">
                {initials(user.fullName)}
              </div>
              <div className="mt-3 text-lg font-bold text-slate-900">{user.fullName}</div>
              <div className="mt-1 flex items-center gap-1.5 text-sm text-slate-500">
                <Mail className="h-3.5 w-3.5" aria-hidden /> {user.email}
              </div>
              {user.phone ? (
                <div className="mt-1 flex items-center gap-1.5 text-sm text-slate-500">
                  <Phone className="h-3.5 w-3.5" aria-hidden /> {user.phone}
                </div>
              ) : null}
              <div className="mt-3 flex flex-wrap justify-center gap-2">
                <Badge tone={user.role === 'ADMIN' ? 'purple' : user.role === 'FUNDS_PROVIDER' ? 'info' : 'success'} dot>
                  {ROLE_LABEL[user.role]}
                </Badge>
                <StatusBadge status={user.status} />
              </div>
            </div>
            <dl className="grid grid-cols-2 gap-4 border-t border-slate-100 p-5">
              {user.role === 'ADMIN' ? (
                <DetailItem label="KYC">
                  <span className="text-xs text-slate-500">Not applicable for administrators</span>
                </DetailItem>
              ) : (
                <DetailItem label="KYC status">
                  <StatusBadge status={user.kycStatus} />
                </DetailItem>
              )}
              <DetailItem label="Account ID">#{user.id}</DetailItem>
              <DetailItem label="Member since">{formatDateTime(user.createdAt)}</DetailItem>
              <DetailItem label="Last sign-in">{user.lastLoginAt ? formatDateTime(user.lastLoginAt) : '—'}</DetailItem>
            </dl>
          </Card>

          <div className="rounded-2xl border border-brand-100 bg-brand-50/60 p-4 text-xs leading-relaxed text-brand-900">
            <div className="mb-1 flex items-center gap-1.5 text-sm font-semibold"><ShieldCheck className="h-4 w-4" aria-hidden /> Account security</div>
            LendBridge never shares your credentials. Contact your administrator if you believe your account has been accessed without authorization.
          </div>
        </div>
      </div>
    </div>
  );
}
