import { Injectable, type OnApplicationShutdown } from "@nestjs/common";
import { Kafka } from "kafkajs";
import { config } from "../config";
import type { EventPublisher } from "./event-publisher";

@Injectable()
export class KafkaPublisher implements EventPublisher, OnApplicationShutdown {
  private readonly producer = new Kafka({
    clientId: config.serviceName,
    brokers: config.kafkaBrokers,
  }).producer({ idempotent: true, maxInFlightRequests: 1 });

  private connecting?: Promise<void>;

  async publish(key: string, payload: unknown): Promise<void> {
    this.connecting ??= this.producer.connect().catch((error: unknown) => {
      this.connecting = undefined;
      throw error;
    });
    await this.connecting;
    await this.producer.send({
      topic: config.kafkaTopic,
      messages: [{ key, value: JSON.stringify(payload) }],
    });
  }

  async onApplicationShutdown(): Promise<void> {
    if (this.connecting) await this.producer.disconnect();
  }
}
