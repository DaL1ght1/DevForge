import { Module } from "@nestjs/common";
import { EVENT_PUBLISHER } from "./event-publisher";
import { EventsController } from "./events.controller";
import { RabbitPublisher } from "./rabbit.publisher";

@Module({
  controllers: [EventsController],
  providers: [{ provide: EVENT_PUBLISHER, useClass: RabbitPublisher }],
})
export class EventsModule {}
