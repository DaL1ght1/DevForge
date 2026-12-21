import { Controller, Get } from "@nestjs/common";
import { config } from "./config";

@Controller("api/v1")
export class AppController {
  @Get("ping")
  ping(): { service: string; status: string } {
    return { service: config.serviceName, status: "UP" };
  }
}
