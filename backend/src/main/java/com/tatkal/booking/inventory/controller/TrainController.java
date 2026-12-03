package com.tatkal.booking.inventory.controller;

import com.tatkal.booking.inventory.dto.SeatAvailabilityResponseDto;
import com.tatkal.booking.inventory.dto.TrainResponseDto;
import com.tatkal.booking.inventory.service.InventoryService;
import com.tatkal.booking.inventory.service.TrainCatalogService;
import java.time.LocalDate;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public catalog endpoints. Reads are served from the Redis cache-aside layer.
 */
@RestController
@RequestMapping("/api/trains")
public class TrainController {

    private final TrainCatalogService catalogService;
    private final InventoryService inventoryService;

    public TrainController(TrainCatalogService catalogService, InventoryService inventoryService) {
        this.catalogService = catalogService;
        this.inventoryService = inventoryService;
    }

    /** Search trains, e.g. GET /api/trains?source=Mumbai&destination=Delhi */
    @GetMapping
    public ResponseEntity<List<TrainResponseDto>> search(
            @RequestParam(required = false) String source,
            @RequestParam(required = false) String destination) {
        if (source == null || source.isBlank() || destination == null || destination.isBlank()) {
            return ResponseEntity.ok(catalogService.findAllCached());
        }
        return ResponseEntity.ok(catalogService.searchTrains(source.trim(), destination.trim()));
    }

    @GetMapping("/{id}")
    public ResponseEntity<TrainResponseDto> getById(@PathVariable Long id) {
        TrainResponseDto train = catalogService.getTrainById(id);
        if (train == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(train);
    }

    /**
     * Availability across all coach/quota partitions, e.g.
     * GET /api/trains/1/availability?date=2026-11-01
     */
    @GetMapping("/{id}/availability")
    public ResponseEntity<List<SeatAvailabilityResponseDto>> availability(
            @PathVariable Long id,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ResponseEntity.ok(inventoryService.getAvailability(id, date));
    }
}