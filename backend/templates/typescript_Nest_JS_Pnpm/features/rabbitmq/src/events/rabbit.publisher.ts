import { Injectable, Logger, type OnApplicationShutdown } from "@nestjs/common";
import amqp, { type ConfirmChannel } from "amqplib";
import { config } from "../config";
import type { EventPublisher } from "./event-publisher";

@Injectable()
export class RabbitPublisher implements EventPublisher, OnApplicationShutdown {
  private readonly logger = new Logger(RabbitPublisher.name);
  private connection?: Awaited<ReturnType<typeof amqp.connect>>;
  private channel?: Promise<ConfirmChannel>;

  async publish(key: string, payload: unknown): Promise<void> {
    this.channel ??= this.open().catch((error: unknown) => {
      this.channel = undefined;
      throw error;
    });
    const channel = await this.channel;
    channel.sendToQueue(config.rabbitmqQueue, Buffer.from(JSON.stringify(payload)), {
      persistent: true,
      messageId: key,
      contentType: "application/json",
    });
    await channel.waitForConfirms();
  }

  async onApplicationShutdown(): Promise<void> {
    await this.connection?.close();
  }

  private async open(): Promise<ConfirmChannel> {
    const connection = await amqp.connect(config.rabbitmqUrl);
    connection.on("error", (error: unknown) => this.logger.error("RabbitMQ connection error", error));
    connection.on("close", () => {
      this.connection = undefined;
      this.channel = undefined;
    });
    this.connection = connection;
    const channel = await connection.createConfirmChannel();
    await channel.assertQueue(config.rabbitmqQueue, { durable: true });
    return channel;
  }
}
