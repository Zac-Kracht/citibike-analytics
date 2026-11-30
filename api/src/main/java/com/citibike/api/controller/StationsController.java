package com.citibike.api.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import com.citibike.api.model.dto.StationsResponseDTO;
import com.citibike.api.model.dto.TopDestinationsDTO;
import com.citibike.api.service.StationsService;
import com.citibike.api.service.TopDestinationsService;

import java.util.List;

@RestController
@RequestMapping("/api/v1/stations")
@RequiredArgsConstructor
public class StationsController {

    private final StationsService stationsService;
    private final TopDestinationsService topDestinationsService;

    @GetMapping
    public ResponseEntity<List<StationsResponseDTO>> getStations() {
        return ResponseEntity.ok(stationsService.getAllStations());
    }

    @GetMapping("/{stationId}/top-destinations")
    public ResponseEntity<TopDestinationsDTO> getTopDestinations(
        @PathVariable String stationId,
        @RequestParam(defaultValue = "5") int limit) {
        return ResponseEntity.ok(
            topDestinationsService.getTopDestinations(stationId, limit)
        );
    }
    
}
