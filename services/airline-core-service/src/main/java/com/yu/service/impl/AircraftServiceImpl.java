package com.yu.service.impl;

import com.yu.mapper.AircraftMapper;
import com.yu.model.Aircraft;
import com.yu.model.Airline;
import com.yu.repository.AircraftRepository;
import com.yu.repository.AirlineRepository;
import com.yu.service.AircraftService;
import com.yu.payload.request.AircraftRequest;
import com.yu.payload.response.AircraftResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AircraftServiceImpl implements AircraftService {
    private final AirlineRepository airlineRepository;
    private final AircraftRepository aircraftRepository;

    @Override
    public AircraftResponse createAircraft(AircraftRequest aircraftRequest, Long ownerId) throws Exception {
        Airline airline = airlineRepository.findByOwnerId(ownerId).orElseThrow(
                () -> new Exception("airline not exist for this ownerId")
        );

        return saveNew(aircraftRequest,airline);
    }

    @Override
    public AircraftResponse register(Long airlineId,AircraftRequest request) {
        Airline airline=airlineRepository.findById(airlineId).orElseThrow(
                () -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
        return saveNew(request,airline);
    }

    @Override
    public List<AircraftResponse> fleet(Long airlineId) {
        return aircraftRepository.findByAirlineId(airlineId).stream().map(AircraftMapper::toResponse).toList();
    }

    private AircraftResponse saveNew(AircraftRequest aircraftRequest,Airline airline) {
        Aircraft aircraft = AircraftMapper.toEntity(aircraftRequest, airline);
        if (aircraftRepository.existsByCode(aircraft.getCode())){
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Aircraft code already registered");
        }
        validateLayout(aircraft);
        try {
            return AircraftMapper.toResponse(aircraftRepository.saveAndFlush(aircraft));
        } catch (org.springframework.dao.DataIntegrityViolationException ex) {
            if (aircraftRepository.existsByCode(aircraft.getCode()))
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"Aircraft code already registered");
            throw ex;
        }
    }

    private void validateLayout(Aircraft aircraft) {
        long seats=aircraft.configuredSeats();
        if (seats < 1 || seats > aircraft.getSeatingCapacity())
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Configured seats must be between one and capacity");
    }

    @Override
    public AircraftResponse updateAircraft(Long id, AircraftRequest request, Long ownerId) throws Exception {
        Airline airline = airlineRepository.findByOwnerId(ownerId).orElseThrow(
                () -> new Exception("Airline not exist with ownerId")
        );
        Aircraft aircraft = aircraftRepository.findByIdAndAirlineId(id, airline.getId());
        if (aircraft == null){
            throw new Exception("Aircraft not exist with id");
        }
        if (request.getCode() != null
                && !aircraft.getCode().equals(request.getCode())
                && aircraftRepository.existsByCode(request.getCode())){
            throw new Exception("code already exist with another aircraft");
        }
        AircraftMapper.updateEntity(aircraft, request);
        validateLayout(aircraft);
        return AircraftMapper.toResponse(
                aircraftRepository.save(aircraft)
        );
    }

    @Override
    public void deleteAircraft(Long id, Long ownerId) throws Exception {
        Airline airline = airlineRepository.findByOwnerId(ownerId).orElseThrow(
                () -> new Exception("Airline not exist with ownerId")
        );
        Aircraft aircraft = aircraftRepository.findByIdAndAirlineId(id, airline.getId());
        if (aircraft == null){
            throw new Exception("Aircraft not exist with id");
        }
        aircraftRepository.delete(aircraft);
    }

    @Override
    public AircraftResponse getAircraftById(Long id) throws Exception {
        Aircraft aircraft = aircraftRepository.findById(id).orElseThrow(
                () -> new Exception("Aircraft not exist with id")
        );
        return AircraftMapper.toResponse(aircraft);
    }

    @Override
    public List<AircraftResponse> listAllAircraftByOwner(Long ownerId) throws Exception {
        Airline airline = airlineRepository.findByOwnerId(ownerId).orElseThrow(
                () -> new Exception("Airline not exist with ownerId")
        );

        return aircraftRepository.findByAirlineId(airline.getId())
                .stream()
                .map(AircraftMapper::toResponse)
                .toList();
    }
}
