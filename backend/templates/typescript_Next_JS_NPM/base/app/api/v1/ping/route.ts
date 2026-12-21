import { config } from "../../../../lib/config";

export const dynamic = "force-dynamic";

export function GET(): Response {
  return Response.json({ service: config.serviceName, status: "UP" });
}
