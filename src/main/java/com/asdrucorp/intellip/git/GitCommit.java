package com.asdrucorp.intellip.git;

/**
 * One commit of the history.
 *
 * @param hash    short commit id
 * @param author  author name
 * @param date    relative date ({@code 2 hours ago})
 * @param subject first line of the message
 * @param refs    branches and tags pointing at it ({@code HEAD -> main, tag: v1.0.0}), empty for none
 */
public record GitCommit(String hash, String author, String date, String subject, String refs) {
}
