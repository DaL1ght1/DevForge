import { Module } from "@nestjs/common";
import { EVENT_PUBLISHER } from "./event-publisher";
import { EventsController } from "./events.controller";
import { KafkaPublisher } from "./kafka.publisher";

@Module({
  controllers: [EventsController],
  providers: [{ provide: EVENT_PUBLISHER, useClass: KafkaPublisher }],
})
export class EventsModule {}
