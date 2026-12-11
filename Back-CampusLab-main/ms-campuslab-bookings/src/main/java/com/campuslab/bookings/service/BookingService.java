package com.campuslab.bookings.service;

import com.campuslab.bookings.dto.BookingDTO;
import com.campuslab.bookings.dto.BookingStreamEventDTO;
import com.campuslab.bookings.entity.BookingEntity;
import com.campuslab.bookings.repository.BookingRepository;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BookingService {

    private final BookingRepository bookingRepository;
    private final BookingKafkaProducer bookingKafkaProducer;
    private final BookingEventPublisher bookingEventPublisher;

    @PostConstruct
    public void seedInitialData() {
        if (bookingRepository.count() == 0) {
            bookingRepository.save(new BookingEntity("1", "estudiante@duocuc.cl", "LAB-101", "Laboratorio de Redes",
                    LocalDateTime.now().plusDays(1), LocalDateTime.now().plusDays(1).plusHours(2), "SOLICITADA"));
            bookingRepository.save(new BookingEntity("2", "estudiante2@duocuc.cl", "EQU-202", "Osciloscopio Digital",
                    LocalDateTime.now().plusDays(2), LocalDateTime.now().plusDays(2).plusHours(1), "APROBADA"));
        }
    }

    public List<BookingDTO> getAllBookings() {
        return bookingRepository.findAll().stream().map(this::toDTO).toList();
    }

    public Optional<BookingDTO> getBookingById(String id) {
        return bookingRepository.findById(id).map(this::toDTO);
    }

    public BookingDTO createBooking(BookingDTO booking) {
        String id = UUID.randomUUID().toString();
        String status = booking.getStatus() == null ? "SOLICITADA" : booking.getStatus();

        BookingEntity entity = BookingEntity.builder()
                .id(id)
                .userEmail(booking.getUserEmail())
                .resourceId(booking.getResourceId())
                .resourceName(booking.getResourceName())
                .startDate(booking.getStartDate())
                .endDate(booking.getEndDate())
                .status(status)
                .build();

        BookingDTO saved = toDTO(bookingRepository.save(entity));

        // 1. Publicar evento en Apache Kafka
        publishToKafka("BOOKING_CREATED", saved);

        // 2. Publicar evento en RabbitMQ
        bookingEventPublisher.publishBookingCreated(Map.of(
                "eventType", "BOOKING_CREATED",
                "bookingId", saved.getId(),
                "resourceId", saved.getResourceId(),
                "userEmail", saved.getUserEmail(),
                "status", saved.getStatus(),
                "timestamp", LocalDateTime.now().toString()
        ));

        return saved;
    }

    public Optional<BookingDTO> updateStatus(String id, String newStatus) {
        return bookingRepository.findById(id).map(entity -> {
            entity.setStatus(newStatus);
            BookingDTO updated = toDTO(bookingRepository.save(entity));

            publishToKafka("BOOKING_STATUS_UPDATED", updated);
            bookingEventPublisher.publishBookingCreated(Map.of(
                    "eventType", "BOOKING_STATUS_UPDATED",
                    "bookingId", updated.getId(),
                    "resourceId", updated.getResourceId(),
                    "userEmail", updated.getUserEmail(),
                    "status", updated.getStatus(),
                    "timestamp", LocalDateTime.now().toString()
            ));

            return updated;
        });
    }

    private BookingDTO toDTO(BookingEntity e) {
        return new BookingDTO(
                e.getId(),
                e.getUserEmail(),
                e.getResourceId(),
                e.getResourceName(),
                e.getStartDate(),
                e.getEndDate(),
                e.getStatus()
        );
    }

    private void publishToKafka(String eventType, BookingDTO booking) {
        BookingStreamEventDTO event = BookingStreamEventDTO.builder()
                .eventId(UUID.randomUUID().toString())
                .eventType(eventType)
                .bookingId(booking.getId())
                .resourceId(booking.getResourceId())
                .userId(booking.getUserEmail())
                .status(booking.getStatus())
                .timestamp(LocalDateTime.now())
                .build();

        bookingKafkaProducer.publishBookingEvent(event);
    }
}