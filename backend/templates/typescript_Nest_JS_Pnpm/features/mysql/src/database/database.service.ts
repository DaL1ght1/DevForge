import { Injectable, type OnApplicationShutdown, type OnModuleInit } from "@nestjs/common";
import mysql from "mysql2/promise";
import { config } from "../config";
import { ReadinessRegistry } from "../health/readiness.registry";

@Injectable()
export class DatabaseService implements OnModuleInit, OnApplicationShutdown {
  readonly pool = mysql.createPool({
    uri: config.databaseUrl,
    connectionLimit: 10,
    connectTimeout: 3000,
  });

  constructor(private readonly readiness: ReadinessRegistry) {}

  onModuleInit(): void {
    this.readiness.register("database", () => this.ping());
  }

  async ping(): Promise<void> {
    await this.pool.query("SELECT 1");
  }

  async onApplicationShutdown(): Promise<void> {
    await this.pool.end();
  }
}
