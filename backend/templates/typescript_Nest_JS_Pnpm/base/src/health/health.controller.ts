import { Controller, Get, Res } from "@nestjs/common";
import type { Response } from "express";
import { ReadinessRegistry } from "./readiness.registry";

const CHECK_TIMEOUT_MS = 2000;

function withTimeout(task: Promise<void>, ms: number): Promise<void> {
  let timer: NodeJS.Timeout | undefined;
  const timeout = new Promise<never>((_, reject) => {
    timer = setTimeout(() => reject(new Error(`timed out after ${ms} ms`)), ms);
  });
  return Promise.race([task, timeout]).finally(() => clearTimeout(timer));
}

@Controller("health")
export class HealthController {
  constructor(private readonly readiness: ReadinessRegistry) {}

  @Get()
  live(): { status: string } {
    return { status: "UP" };
  }

  @Get("ready")
  async ready(@Res({ passthrough: true }) res: Response) {
    const results = await Promise.all(
      this.readiness.entries().map(async ([name, check]) => {
        try {
          await withTimeout(check(), CHECK_TIMEOUT_MS);
          return [name, "UP"] as const;
        } catch (error) {
          return [name, error instanceof Error ? error.message : String(error)] as const;
        }
      }),
    );
    const healthy = results.every(([, status]) => status === "UP");
    res.status(healthy ? 200 : 503);
    return { status: healthy ? "UP" : "DOWN", dependencies: Object.fromEntries(results) };
  }
}
