package com.yu.service.impl;

import com.yu.mapper.AirportMapper;
import com.yu.model.Airport;
import com.yu.model.City;
import com.yu.payload.request.AirportRequest;
import com.yu.payload.response.AirportResponse;
import com.yu.repository.AirportRepository;
import com.yu.repository.CityRepository;
import com.yu.service.AirportService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AirportServiceImpl implements AirportService {
    private final AirportRepository airportRepository;
    private final CityRepository cityRepository;

    @Override
    public AirportResponse createAirport(AirportRequest airportRequest) throws Exception {

        if(airportRepository.findByIataCode(airportRequest.getIataCode()).isPresent()){
            throw new Exception("Airport with Iata Code Already Exist");
        }

        City city = cityRepository.findById(airportRequest.getCityId())
                .orElseThrow(
                        ()-> new Exception("City not found")
                );
        Airport airport = AirportMapper.toEntity(airportRequest);
        airport.setCity(city);
        Airport savedAirport = airportRepository.save(airport);
        return AirportMapper.toResponse(savedAirport);
    }

    @Override
    public AirportResponse getAirportById(Long id) throws Exception {

        Airport airport =  airportRepository.findById(id).orElseThrow(
                ()-> new Exception("airport not exist with given id")
        );
        return AirportMapper.toResponse(airport);
    }

    @Override
    public List<AirportResponse> getAllAirports() {
        return airportRepository.findAll().stream()
                .map(AirportMapper::toResponse)
                .collect(Collectors.toList());
    }

    @Override
    public AirportResponse updateAirport(Long id, AirportRequest request) throws Exception {
        Airport existingairport = airportRepository.findById(id).orElseThrow(
                ()-> new Exception("airport not exist with id")
        );
        if(request.getIataCode() != null
                && !existingairport.getIataCode().equals(request.getIataCode())
                && airportRepository.findByIataCode(request.getIataCode()).isPresent()){
                    throw new Exception("Airport with Iata code already Exist");

        }
        AirportMapper.updateEntity(request, existingairport);
        Airport updatedAirport = airportRepository.save(existingairport);
        return AirportMapper.toResponse(updatedAirport);
    }

    @Override
    public void deleteAirport(Long id) throws Exception {
        Airport airport = airportRepository.findById(id).orElseThrow(
                ()-> new Exception("airport not exist with id")
        );
        airportRepository.delete(airport);
    }

    @Override
    public List<AirportResponse> getAirportByCityId(Long cityId) {
        return airportRepository.findByCityId(cityId)
                .stream()
                .map(AirportMapper::toResponse)
                .collect(Collectors.toList());

    }
}
