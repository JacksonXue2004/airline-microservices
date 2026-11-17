package com.yu.payload.request;

import com.yu.enums.AircraftStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.*;

import java.time.LocalDate;

@NoArgsConstructor
@AllArgsConstructor
@Getter
@Setter
@Builder
public class AircraftRequest {

        @NotBlank(message = "Aircraft code is required")
        private String code;

        @NotBlank(message = "Aircraft model is required")
        private String model;

        @NotBlank(message = "Manufacturer is required")
        private String manufacturer;


        @Positive(message = "Seating capacity must be positive")
        private Integer seatingCapacity;

        @Positive(message = "Economy seats must be positive")
        private Integer economySeats;

        @Positive(message = "premium economy seats must be positive")
        private Integer premiumEconomySeats;

        @Positive(message = "business seats must be positive")
        private Integer businessSeats;
        @Positive(message = "First class seats must be positive")
        private Integer firstClassSeats;

        @Positive(message = "Cruising speed must be positive")
        private Integer cruisingSpeedKmh;

        @Positive(message = "Range must be positive")
        private Integer rangeKm;

        @Positive(message = "Max altitude must be positive")
        private Integer maxAltitudeFt;

        @Positive(message = "Year of manufacture must be positive")
        private Integer yearOfManufacture;

        private LocalDate registrationDate;
        private LocalDate nextMaintenanceDate;

        @NotNull(message = "Status is required")
        private AircraftStatus status;

        @NotNull(message = "Availability status is required")
        private Boolean isAvailable;

        private Long currentAirportId;
    }
