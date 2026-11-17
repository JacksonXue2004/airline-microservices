package com.yu.payload.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.yu.embeddable.Address;
import com.yu.embeddable.GeoCode;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.ManyToOne;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.ZoneId;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AirportResponse {
    private Long id;


    private String iataCode;


    private String name;

    private String detailedName;

    private Address address;


    private GeoCode geoCode;


    private ZoneId timeZone;


    private CityResponse city;

}
