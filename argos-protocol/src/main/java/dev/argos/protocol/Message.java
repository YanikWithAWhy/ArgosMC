package dev.argos.protocol;

/** A message sent over the WebSocket between an Agent or Gateway and the Core. */
public sealed interface Message permits Hello, Welcome, EventBatch, Ack, Request, Response, Push {
}
