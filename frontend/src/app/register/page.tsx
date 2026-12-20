"use client";

import Link from "next/link";
import React, { useState } from "react";
import { useAuth } from "@/context/AuthContext";
import { Button } from "@/components/ui/Button";
import { Input } from "@/components/ui/Input";
import { AuthFrame } from "@/components/auth/AuthFrame";
import { SocialButtons } from "@/components/common/SocialButtons";
import { ErrorAlert } from "@/components/common/ErrorAlert";

export default function RegisterPage() {
  const { register } = useAuth();
  const [form, setForm] = useState({
    username: "",
    email: "",
    password: "",
    firstName: "",
    lastName: "",
  });
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);

  const onChange = (key: keyof typeof form, value: string) => {
    setForm((current) => ({ ...current, [key]: value }));
  };

  const handleSubmit = async (e: React.SubmitEvent<HTMLFormElement>) => {
    e.preventDefault();
    setError(null);

    if (form.password.length < 8) {
      setError("Password must contain at least 8 characters");
      return;
    }

    setLoading(true);

    try {
      await register(form);
    } catch (err: unknown) {
      const message =
        err instanceof Error ? err.message : "Unable to complete registration";
      setError(message);
    } finally {
      setLoading(false);
    }
  };

  return (
    <AuthFrame
      title="Create your account"
      intro={
        <>
          Already have one?{" "}
          <Link
            href="/login"
            className="font-medium text-cyan underline-offset-4 hover:underline"
          >
            Sign in
          </Link>
        </>
      }
    >
      <form onSubmit={handleSubmit} className="space-y-5">
        <ErrorAlert error={error} />
        <SocialButtons />
        <div className="grid gap-4 sm:grid-cols-2">
          <Input
            label="First name"
            id="firstName"
            name="firstName"
            autoComplete="given-name"
            value={form.firstName}
            onChange={(e) => onChange("firstName", e.target.value)}
            required
          />
          <Input
            label="Last name"
            id="lastName"
            name="lastName"
            autoComplete="family-name"
            value={form.lastName}
            onChange={(e) => onChange("lastName", e.target.value)}
            required
          />
        </div>
        <Input
          label="Username"
          id="username"
          name="username"
          autoComplete="username"
          value={form.username}
          onChange={(e) => onChange("username", e.target.value)}
          required
        />
        <Input
          label="Email"
          id="email"
          name="email"
          type="email"
          autoComplete="email"
          value={form.email}
          onChange={(e) => onChange("email", e.target.value)}
          required
        />
        <Input
          label="Password"
          id="password"
          name="password"
          type={showPassword ? "text" : "password"}
          autoComplete="new-password"
          minLength={8}
          hint="At least 8 characters"
          value={form.password}
          onChange={(e) => onChange("password", e.target.value)}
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
        <Button type="submit" size="lg" className="w-full" isLoading={loading}>
          Create account
        </Button>
      </form>
    </AuthFrame>
  );
}
