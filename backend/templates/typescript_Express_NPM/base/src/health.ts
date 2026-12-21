import { Router } from "express";

export interface ReadinessCheck {
  name: string;
  check: () => Promise<void>;
}

const CHECK_TIMEOUT_MS = 2000;

function withTimeout(task: Promise<void>, ms: number): Promise<void> {
  let timer: NodeJS.Timeout | undefined;
  const timeout = new Promise<never>((_, reject) => {
    timer = setTimeout(() => reject(new Error(`timed out after ${ms} ms`)), ms);
  });
  return Promise.race([task, timeout]).finally(() => clearTimeout(timer));
}

export function healthRouter(checks: ReadinessCheck[]): Router {
  const router = Router();

  router.get("/health", (_req, res) => {
    res.json({ status: "UP" });
  });

  router.get("/health/ready", async (_req, res) => {
    const results = await Promise.all(
      checks.map(async ({ name, check }) => {
        try {
          await withTimeout(check(), CHECK_TIMEOUT_MS);
          return [name, "UP"] as const;
        } catch (error) {
          return [name, error instanceof Error ? error.message : String(error)] as const;
        }
      }),
    );
    const healthy = results.every(([, status]) => status === "UP");
    res
      .status(healthy ? 200 : 503)
      .json({ status: healthy ? "UP" : "DOWN", dependencies: Object.fromEntries(results) });
  });

  return router;
}
