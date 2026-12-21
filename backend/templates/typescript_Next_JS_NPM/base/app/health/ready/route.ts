import { checkReadiness, readinessChecks } from "../../../lib/readiness";

export const dynamic = "force-dynamic";

export function GET(): Promise<Response> {
  return checkReadiness(readinessChecks());
}
