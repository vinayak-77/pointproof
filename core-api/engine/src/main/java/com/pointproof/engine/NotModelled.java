package com.pointproof.engine;

/** A clause the building blocks cannot express. Shown as not calculated; never computed. */
public record NotModelled(String key, String quote, String reason) {
}
