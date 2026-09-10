package com.hawkins.gallery.repository;

/** Read-only projection of a person and their number of face examples. */
public record KnownPersonExampleCount(String id, String displayName, long exampleCount) {}
