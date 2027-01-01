"use client";

import { Page, PageHeader } from "@/components/layout/PageHeader";
import { SubmitEvent, useEffect, useState } from "react";
import { CheckCircle2, KeyRound, Save } from "lucide-react";
import { Button } from "@/components/ui/Button";
import {
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/Card";
import { Input } from "@/components/ui/Input";
import { ErrorAlert } from "@/components/common/ErrorAlert";
import { useAuth } from "@/context/AuthContext";
import { usersApi } from "@/lib/api/users";
import { TokensCard } from "@/components/profile/TokensCard";

export default function ProfilePage() {
  const { user, refreshProfile } = useAuth();
  const [form, setForm] = useState({
    username: "",
    email: "",
    firstName: "",
    lastName: "",
    password: "",
    currentPassword: "",
  });
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);

  useEffect(() => {
    if (!user) return;
    const nextForm = {
      username: user.username,
      email: user.email,
      firstName: user.firstName,
      lastName: user.lastName,
      password: "",
      currentPassword: "",
    };
    queueMicrotask(() => setForm(nextForm));
  }, [user]);

  const update = (key: keyof typeof form, value: string) =>
    setForm((current) => ({ ...current, [key]: value }));

  const needsCurrentPassword =
    form.password.length > 0 ||
    (!!user && form.email.trim().toLowerCase() !== user.email.toLowerCase());

  const handleSubmit = async (event: SubmitEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!user) return;
    setSaving(true);
    setError(null);
    setSaved(false);
    try {
      await usersApi.update(user.id, {
        ...form,
        password: form.password || undefined,
        currentPassword: needsCurrentPassword
          ? form.currentPassword || undefined
          : undefined,
      });
      await refreshProfile();
      setForm((current) => ({
        ...current,
        password: "",
        currentPassword: "",
      }));
      setSaved(true);
    } catch (err) {
      setError(
        err instanceof Error ? err.message : "Unable to update your profile",
      );
    } finally {
      setSaving(false);
    }
  };

  return (
    <Page className="max-w-3xl">
      <PageHeader
        title="Account"
        description="Your name and email appear as the owner of the services you create."
      />
      <Card className="border-line bg-panel">
        <CardHeader>
          <CardTitle className="text-base">Profile</CardTitle>
          <CardDescription>
            Changes are saved to the DevForge backend.
          </CardDescription>
        </CardHeader>
        <CardContent>
          <form onSubmit={handleSubmit} className="space-y-5">
            <ErrorAlert error={error} />
            {saved && (
              <p
                className="flex items-center gap-2 text-sm text-ok"
                role="status"
              >
                <CheckCircle2 className="h-4 w-4" /> Profile updated
                successfully.
              </p>
            )}
            <div className="grid gap-4 sm:grid-cols-2">
              <Input
                label="First name"
                value={form.firstName}
                onChange={(e) => update("firstName", e.target.value)}
                required
              />
              <Input
                label="Last name"
                value={form.lastName}
                onChange={(e) => update("lastName", e.target.value)}
                required
              />
              <Input
                label="Username"
                value={form.username}
                onChange={(e) => update("username", e.target.value)}
                autoComplete="username"
                required
              />
              <Input
                label="Email"
                type="email"
                value={form.email}
                onChange={(e) => update("email", e.target.value)}
                autoComplete="email"
                required
              />
            </div>
            <div className="space-y-4 border-t border-line pt-5">
              <Input
                label="New password"
                type="password"
                value={form.password}
                onChange={(e) => update("password", e.target.value)}
                autoComplete="new-password"
                placeholder="Leave blank to keep your current password"
                leftIcon={<KeyRound className="h-4 w-4" />}
              />
              {needsCurrentPassword && (
                <Input
                  label="Current password"
                  type="password"
                  value={form.currentPassword}
                  onChange={(e) => update("currentPassword", e.target.value)}
                  autoComplete="current-password"
                  placeholder="Required to change your email or password"
                  hint="Not needed if you only sign in with Google or GitHub."
                  leftIcon={<KeyRound className="h-4 w-4" />}
                />
              )}
            </div>
            <div className="flex justify-end border-t border-line pt-4">
              <Button
                type="submit"
                isLoading={saving}
                className="bg-signal hover:bg-signal"
              >
                <Save className="h-4 w-4" /> Save changes
              </Button>
            </div>
          </form>
        </CardContent>
      </Card>
      <div className="mt-6">
        <TokensCard />
      </div>
    </Page>
  );
}
