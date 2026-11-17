package com.yu.payload.response;


import com.yu.embeddable.Support;
import com.yu.enums.AirlineStatus;
import com.yu.payload.dto.UserDTO;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.*;

import java.time.Instant;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AirlineResponse {

    private Long id;


    private String iataCode;

    private String icaoCode;

    private String name;


    private String alias;

    private String logoUrl;

    private String website;


    private AirlineStatus status = AirlineStatus.ACTIVE;

    private String alliance;

    private Instant createdAt;
    private Instant updatedAt;

    private Long ownerId;
    private UserDTO owner;
    private Long updatedById;

    private CityResponse headquartersCity;

    private Support support;

}
