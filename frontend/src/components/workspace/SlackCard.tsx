"use client";

import { FormEvent, useEffect, useState } from "react";
import { MessageSquare } from "lucide-react";
import { notificationsApi } from "@/lib/api/notifications";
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
import type { NotificationType, SlackSettings } from "@/types/api";

const EVENTS: { type: NotificationType; label: string }[] = [
  {
    type: "SERVICE_READY",
    label: "A service or application is ready on GitHub",
  },
  {
    type: "PROVISIONING_FAILED",
    label: "Creating a service or application failed",
  },
  { type: "TEMPLATE_UPDATE", label: "A template used here has a new version" },
];

const WEBHOOK =
  /^https:\/\/hooks\.slack\.com\/services\/[A-Za-z0-9_/-]{10,200}$/;

function asError(err: unknown): Error {
  return err instanceof Error ? err : new Error(String(err));
}

export function SlackCard({ workspaceId }: { workspaceId: string }) {
  const [settings, setSettings] = useState<SlackSettings | null>(null);
  const [events, setEvents] = useState<NotificationType[]>([]);
  const [webhook, setWebhook] = useState("");
  const [saving, setSaving] = useState(false);
  const [testing, setTesting] = useState(false);
  const [status, setStatus] = useState<string | null>(null);
  const [error, setError] = useState<Error | null>(null);

  useEffect(() => {
    let cancelled = false;
    notificationsApi
      .slack(workspaceId)
      .then((s) => {
        if (cancelled) return;
        setSettings(s);
        setEvents(s.events);
      })
      .catch((err) => {
        if (!cancelled) setError(asError(err));
      });
    return () => {
      cancelled = true;
    };
  }, [workspaceId]);

  const save = async (slackWebhook: string | null, message: string) => {
    setSaving(true);
    setError(null);
    setStatus(null);
    try {
      const next = await notificationsApi.updateSlack(workspaceId, {
        slackWebhook,
        events,
      });
      setSettings(next);
      setWebhook("");
      setStatus(message);
    } catch (err) {
      setError(asError(err));
    } finally {
      setSaving(false);
    }
  };

  const submit = (e: FormEvent) => {
    e.preventDefault();
    const trimmed = webhook.trim();
    void save(trimmed || null, trimmed ? "Slack is connected." : "Saved.");
  };

  const test = async () => {
    setTesting(true);
    setError(null);
    setStatus(null);
    try {
      const { delivered } = await notificationsApi.testSlack(workspaceId);
      setStatus(
        delivered
          ? "Test message sent. Check the Slack channel."
          : "Slack did not accept the message. Check the webhook URL.",
      );
    } catch (err) {
      setError(asError(err));
    } finally {
      setTesting(false);
    }
  };

  const invalid = webhook.trim() !== "" && !WEBHOOK.test(webhook.trim());

  return (
    <Card className="border-line bg-panel">
      <CardHeader className="pb-3 border-b border-line">
        <CardTitle className="text-sm text-ink flex items-center gap-2">
          <MessageSquare className="h-4 w-4 text-cyan" />
          Slack
        </CardTitle>
        <CardDescription>
          Post service and template updates to a Slack channel. Everyone also
          gets them in the bell.
        </CardDescription>
      </CardHeader>
      <CardContent className="p-5 text-sm">
        {!settings ? (
          error ? (
            <ErrorAlert error={error} />
          ) : (
            <p className="text-ink-3">Loading</p>
          )
        ) : (
          <form onSubmit={submit} className="space-y-4">
            <Input
              label={
                settings.slackConfigured
                  ? "Replace webhook URL"
                  : "Incoming webhook URL"
              }
              id="slack-webhook"
              type="url"
              autoComplete="off"
              spellCheck={false}
              className="font-mono"
              placeholder="https://hooks.slack.com/services/…"
              value={webhook}
              onChange={(e) => setWebhook(e.target.value)}
              error={
                invalid
                  ? "Use the URL Slack gives you for an incoming webhook."
                  : undefined
              }
              hint={
                settings.slackConfigured
                  ? "A webhook is connected. It is stored encrypted and never shown again."
                  : "In Slack, add the Incoming Webhooks app to a channel and paste its URL."
              }
            />
            <fieldset className="space-y-2">
              <legend className="mb-1 font-medium text-ink">
                Send to Slack when
              </legend>
              {EVENTS.map((e) => (
                <label
                  key={e.type}
                  className="flex items-center gap-2 text-ink-2"
                >
                  <input
                    type="checkbox"
                    className="size-4 accent-[var(--color-cyan)]"
                    checked={events.includes(e.type)}
                    onChange={(ev) =>
                      setEvents((prev) =>
                        ev.target.checked
                          ? [...prev, e.type]
                          : prev.filter((t) => t !== e.type),
                      )
                    }
                  />
                  {e.label}
                </label>
              ))}
            </fieldset>
            <div role="status" aria-live="polite" className="text-ink-2">
              {status}
            </div>
            <ErrorAlert error={error} />
            <div className="flex flex-wrap gap-2">
              <Button type="submit" isLoading={saving} disabled={invalid}>
                Save
              </Button>
              {settings.slackConfigured && (
                <>
                  <Button
                    type="button"
                    variant="outline"
                    isLoading={testing}
                    onClick={test}
                  >
                    Send test message
                  </Button>
                  <Button
                    type="button"
                    variant="ghost"
                    disabled={saving}
                    onClick={() => void save("", "Slack is disconnected.")}
                  >
                    Disconnect
                  </Button>
                </>
              )}
            </div>
          </form>
        )}
      </CardContent>
    </Card>
  );
}
