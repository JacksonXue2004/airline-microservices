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

        Aircraft aircraft = AircraftMapper.toEntity(aircraftRequest, airline);
        if (aircraftRepository.existsByCode(aircraft.getCode())){
            throw new Exception("code already exist with another aircraft");
        }
        if (aircraft.getSeatingCapacity() < aircraft.getTotalSeats()){
            throw new Exception("Total configured seats cannot exceed seating capacity");
        }
        return AircraftMapper.toResponse(aircraftRepository.save(aircraft));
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
