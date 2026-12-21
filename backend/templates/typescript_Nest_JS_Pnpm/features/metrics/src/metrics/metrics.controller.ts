import { Controller, Get, Res } from "@nestjs/common";
import type { Response } from "express";
import { register } from "prom-client";

@Controller("metrics")
export class MetricsController {
  @Get()
  async metrics(@Res() res: Response): Promise<void> {
    res.set("Content-Type", register.contentType).send(await register.metrics());
  }
}
