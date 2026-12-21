import { Injectable, type OnApplicationShutdown, type OnModuleInit } from "@nestjs/common";
import { type Db, MongoClient } from "mongodb";
import { config } from "../config";
import { ReadinessRegistry } from "../health/readiness.registry";

@Injectable()
export class DatabaseService implements OnModuleInit, OnApplicationShutdown {
  private readonly client = new MongoClient(config.databaseUrl, { serverSelectionTimeoutMS: 3000 });

  constructor(private readonly readiness: ReadinessRegistry) {}

  get db(): Db {
    return this.client.db();
  }

  onModuleInit(): void {
    this.readiness.register("database", () => this.ping());
  }

  async ping(): Promise<void> {
    await this.client.db().command({ ping: 1 });
  }

  async onApplicationShutdown(): Promise<void> {
    await this.client.close();
  }
}
