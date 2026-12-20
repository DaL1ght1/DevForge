"use client";

import Link from "next/link";
import React, { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { Loader2 } from "lucide-react";
import { useAuth } from "@/context/AuthContext";
import { authApi } from "@/lib/api/auth";
import { Button } from "@/components/ui/Button";
import { Input } from "@/components/ui/Input";
import { AuthFrame } from "@/components/auth/AuthFrame";
import { ErrorAlert } from "@/components/common/ErrorAlert";

const KEY = "devforge_signup_token";

export default function CompleteSignupPage() {
  const router = useRouter();
  const { completeSocialSignup } = useAuth();
  const [form, setForm] = useState({
    email: "",
    username: "",
    firstName: "",
    lastName: "",
    password: "",
  });
  const [showPassword, setShowPassword] = useState(false);
  const [ready, setReady] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    const token = sessionStorage.getItem(KEY);
    if (!token) {
      router.replace("/login");
      return;
    }
    authApi
      .getPendingSignup(token)
      .then((p) => {
        setForm((f) => ({ ...f, ...p, password: "" }));
        setReady(true);
      })
      .catch(() => {
        sessionStorage.removeItem(KEY);
        router.replace("/login");
      });
  }, [router]);

  const onChange = (key: keyof typeof form, value: string) =>
    setForm((f) => ({ ...f, [key]: value }));

  const handleSubmit = async (e: React.SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    setError(null);
    if (form.password.length < 8) {
      setError("Password must contain at least 8 characters");
      return;
    }
    const token = sessionStorage.getItem(KEY);
    if (!token) {
      router.replace("/login");
      return;
    }
    setLoading(true);
    try {
      const res = await authApi.completeSignup({
        signupToken: token,
        username: form.username,
        firstName: form.firstName,
        lastName: form.lastName,
        password: form.password,
      });
      sessionStorage.removeItem(KEY);
      await completeSocialSignup(res);
    } catch (err: unknown) {
      setError(
        err instanceof Error ? err.message : "Unable to complete sign-up",
      );
    } finally {
      setLoading(false);
    }
  };

  if (!ready) {
    return (
      <div className="grid min-h-screen place-items-center">
        <Loader2
          className="size-8 animate-spin text-cyan"
          aria-label="Loading"
        />
      </div>
    );
  }

  return (
    <AuthFrame
      title="Finish signing up"
      intro="Choose a username and password for your DevForge account."
    >
      <form onSubmit={handleSubmit} className="space-y-5">
        <ErrorAlert error={error} />
        <Input label="Email" id="email" value={form.email} readOnly disabled />
        <div className="grid gap-4 sm:grid-cols-2">
          <Input
            label="First name"
            id="firstName"
            autoComplete="given-name"
            value={form.firstName}
            onChange={(e) => onChange("firstName", e.target.value)}
            required
          />
          <Input
            label="Last name"
            id="lastName"
            autoComplete="family-name"
            value={form.lastName}
            onChange={(e) => onChange("lastName", e.target.value)}
            required
          />
        </div>
        <Input
          label="Username"
          id="username"
          autoComplete="username"
          value={form.username}
          onChange={(e) => onChange("username", e.target.value)}
          required
        />
        <Input
          label="Password"
          id="password"
          type={showPassword ? "text" : "password"}
          value={form.password}
          onChange={(e) => onChange("password", e.target.value)}
          autoComplete="new-password"
          hint="At least 8 characters"
          required
        />
        <label className="flex items-center gap-2 text-sm text-ink-2">
          <input
            type="checkbox"
            checked={showPassword}
            onChange={(e) => setShowPassword(e.target.checked)}
            className="size-4 accent-cyan"
          />
          Show password
        </label>
        <Button type="submit" size="lg" isLoading={loading} className="w-full">
          Finish signing up
        </Button>
        <Link
          href="/login"
          className="block text-center text-sm text-ink-2 hover:text-ink"
        >
          Cancel
        </Link>
      </form>
    </AuthFrame>
  );
}
