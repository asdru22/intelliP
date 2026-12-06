package com.asdrucorp.intellip.minecraft;

/** Progress of background data work, for the status bar. {@code busy=false} means the task ended. */
public record MinecraftDataStatusEvent(String message, boolean busy) {
}
