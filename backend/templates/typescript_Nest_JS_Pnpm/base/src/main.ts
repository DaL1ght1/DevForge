import { Logger } from "@nestjs/common";
import { NestFactory } from "@nestjs/core";
import { AppModule } from "./app.module";
import { config } from "./config";
import { configureApp } from "./setup";

async function bootstrap(): Promise<void> {
  const app = configureApp(await NestFactory.create(AppModule));
  app.enableShutdownHooks();
  await app.listen(config.port);
  Logger.log(`${config.serviceName} listening on port ${config.port}`, "Bootstrap");
}

void bootstrap();
