package com.yu.service;

import com.yu.payload.request.AircraftRequest;
import com.yu.payload.response.AircraftResponse;

import java.util.List;

public interface AircraftService {

    AircraftResponse register(Long airlineId, AircraftRequest request);
    List<AircraftResponse> fleet(Long airlineId);

    AircraftResponse createAircraft(AircraftRequest aircraftRequest, Long ownerId) throws Exception;
    AircraftResponse updateAircraft(Long id, AircraftRequest request, Long ownerId) throws Exception;

    void deleteAircraft(Long id, Long ownerId) throws Exception;

    AircraftResponse getAircraftById(Long id) throws Exception;
    List<AircraftResponse> listAllAircraftByOwner(Long ownerId) throws Exception;


}
