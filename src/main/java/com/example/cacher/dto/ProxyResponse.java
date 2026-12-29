package com.example.cacher.dto;
public record ProxyResponse(String content, int statusCode, String contentType, boolean cached) {}
