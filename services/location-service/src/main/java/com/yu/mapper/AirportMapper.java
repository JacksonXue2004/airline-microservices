package com.yu.mapper;

import com.yu.model.Airport;
import com.yu.model.City;
import com.yu.payload.request.AirportRequest;
import com.yu.payload.request.CityRequest;
import com.yu.payload.response.AirportResponse;

public class AirportMapper {

    public static Airport toEntity(AirportRequest request){
        if(request == null){return null;}

        return Airport.builder()
                .iataCode(request.getIataCode())
                .name(request.getName())
                .address(request.getAddress())
                .geoCode(request.getGeoCode())
                .build();
    }

    public static AirportResponse toResponse(Airport airport){
        if(airport == null){return null;}

        return AirportResponse.builder()
                .id(airport.getId())
                .iataCode(airport.getIataCode())
                .name(airport.getName())
                .detailedName(airport.getDetailedName())
                .address(airport.getAddress())
                .geoCode(airport.getGeoCode())
                .city(CityMapper.toResponse(airport.getCity()))
                .build();
    }

    public static void updateEntity(AirportRequest request, Airport existingAirport){
        if (request == null || existingAirport == null) return;
        if (request.getIataCode() != null){
            existingAirport.setIataCode(request.getIataCode());
        }
        if (request.getName() != null){
            existingAirport.setName(request.getName());
        }
        if (request.getAddress() != null){
            existingAirport.setAddress(request.getAddress());
        }
        if (request.getGeoCode() != null){
            existingAirport.setGeoCode(request.getGeoCode());
        }

    }
}
