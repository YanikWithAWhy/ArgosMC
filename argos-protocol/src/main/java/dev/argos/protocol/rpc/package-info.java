/**
 * Request, result and push payloads.
 *
 * <p>Conventions: {@code actor} is the staff member (or reporting player) a request is made for; the Core checks
 * the actor's role, the plugin only passes it on. {@code target} is a player name as typed; the Core resolves it
 * to a known player. A {@code justification} is required wherever it appears.
 */
package dev.argos.protocol.rpc;
