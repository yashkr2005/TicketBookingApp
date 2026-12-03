package com.tatkal.booking.booking.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tatkal.booking.booking.dto.BookingResponseDto;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

/**
 * Thin wrapper over KafkaTemplate used by the Tatkal pipeline to publish
 * booking lifecycle events (Day 16/17).
 */
@Service
public class KafkaProducerService {

    private static final Logger log = LoggerFactory.getLogger(KafkaProducerService.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    @Value("${app.kafka.topics.booking-events}")
    private String bookingEventsTopic;

    public KafkaProducerService(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
    }

    /** Fire-and-forget event with a logged failure (never blocks the booking flow). */
    public void sendBookingEvent(BookingResponseDto event) {
        try {
            kafkaTemplate.send(bookingEventsTopic, String.valueOf(event.trainId()),
                            objectMapper.writeValueAsString(event))
                    .get(5, TimeUnit.SECONDS);
        } catch (Exception ex) {
            log.error("Failed to publish booking event for PNR {}", event.pnr(), ex);
        }
    }
}