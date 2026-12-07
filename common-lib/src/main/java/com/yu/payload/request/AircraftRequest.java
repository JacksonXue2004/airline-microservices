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
        @jakarta.validation.constraints.Size(max=255)
        private String code;

        @NotBlank(message = "Aircraft model is required")
        @jakarta.validation.constraints.Size(max=255)
        private String model;

        @NotBlank(message = "Manufacturer is required")
        @jakarta.validation.constraints.Size(max=50)
        private String manufacturer;


        @NotNull
        @Positive(message = "Seating capacity must be positive")
        private Integer seatingCapacity;

        @jakarta.validation.constraints.PositiveOrZero
        private Integer economySeats;

        @jakarta.validation.constraints.PositiveOrZero
        private Integer premiumEconomySeats;

        @jakarta.validation.constraints.PositiveOrZero
        private Integer businessSeats;
        @jakarta.validation.constraints.PositiveOrZero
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
