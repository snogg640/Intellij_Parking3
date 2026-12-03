package com.sirius.parking.reservation.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/** Publie sur Kafka. La clé = identifiant de la place : les événements d'une même place restent dans l'ordre. */
@Component
@ConditionalOnProperty(name = "sirius.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class KafkaReservationEventPublisher implements ReservationEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaReservationEventPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;
    private final String topic;

    public KafkaReservationEventPublisher(KafkaTemplate<String, String> kafka,
                                          ObjectMapper mapper,
                                          @Value("${sirius.kafka.topic}") String topic) {
        this.kafka = kafka;
        this.mapper = mapper;
        this.topic = topic;
    }

    @Override
    public void publish(ReservationEvent event) {
        try {
            String json = mapper.writeValueAsString(event);
            kafka.send(topic, event.parkingId() + ":" + event.placeId(), json)
                    .whenComplete((result, error) -> {
                        if (error != null) {
                            log.error("Échec de publication sur {} : {}", topic, error.getMessage());
                        } else {
                            log.info("Publié sur {} (partition {}, offset {}) : {}", topic,
                                    result.getRecordMetadata().partition(),
                                    result.getRecordMetadata().offset(), json);
                        }
                    });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Événement non sérialisable", e);
        }
    }
}
