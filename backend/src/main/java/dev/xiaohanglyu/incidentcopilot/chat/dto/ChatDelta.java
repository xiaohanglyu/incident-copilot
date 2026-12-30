package dev.xiaohanglyu.incidentcopilot.chat.dto;

/**
 * The next piece of a streamed reply, to append to the text so far.
 */
public record ChatDelta(String text) {
}
