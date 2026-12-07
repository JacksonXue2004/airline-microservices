package com.yu.payload.response;

public record SeatInventory(int capacity, int held, int sold, int available) {}
