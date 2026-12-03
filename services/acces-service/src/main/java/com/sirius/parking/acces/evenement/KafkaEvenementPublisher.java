package com.sirius.parking.acces.evenement;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/** Publie sur Kafka (même principe que reservation-service). Clé = réservation : ordre garanti par réservation. */
@Component
@ConditionalOnProperty(name = "sirius.kafka.enabled", havingValue = "true", matchIfMissing = true)
public class KafkaEvenementPublisher implements EvenementPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaEvenementPublisher.class);

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;
    private final String topic;

    public KafkaEvenementPublisher(KafkaTemplate<String, String> kafka, ObjectMapper mapper,
                                   @Value("${sirius.kafka.topic}") String topic) {
        this.kafka = kafka;
        this.mapper = mapper;
        this.topic = topic;
    }

    @Override
    public void publier(EvenementAcces evenement) {
        try {
            String json = mapper.writeValueAsString(evenement);
            String cle = evenement.reservationId() == null ? "inconnue" : evenement.reservationId().toString();
            kafka.send(topic, cle, json).whenComplete((resultat, erreur) -> {
                if (erreur != null) {
                    log.error("Échec de publication sur {} : {}", topic, erreur.getMessage());
                } else {
                    log.info("Publié sur {} (offset {}) : {}", topic, resultat.getRecordMetadata().offset(), json);
                }
            });
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Événement non sérialisable", e);
        }
    }
}
