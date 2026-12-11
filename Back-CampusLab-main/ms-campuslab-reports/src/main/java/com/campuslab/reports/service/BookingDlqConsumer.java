package com.campuslab.reports.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

@Slf4j
@Service
public class BookingDlqConsumer {

    @RabbitListener(queues = "campuslab.bookings.dlq")
    public void handleDeadLetterMessage(Message failedMessage) {
        String body = new String(failedMessage.getBody(), StandardCharsets.UTF_8);
        String originalExchange = failedMessage.getMessageProperties().getReceivedExchange();
        String originalRoutingKey = failedMessage.getMessageProperties().getReceivedRoutingKey();
        Object deathHeader = failedMessage.getMessageProperties().getHeaders().get("x-death");

        log.error("[RABBITMQ-DLQ-ALERT] Mensaje no entregado capturado en DLQ | Timestamp: {} | Exchange: {} | RoutingKey: {} | Motivo (x-death): {} | Payload: {}",
                LocalDateTime.now(),
                originalExchange,
                originalRoutingKey,
                deathHeader,
                body);
    }
}