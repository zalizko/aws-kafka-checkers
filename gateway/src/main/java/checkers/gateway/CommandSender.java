package checkers.gateway;

import checkers.messages.Command;
import checkers.messages.MessageSerdes;
import checkers.messages.Topics;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

@Component
class CommandSender implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(CommandSender.class);

    private final KafkaProducer<String, Command> producer;
    private final PlayerNotifier notifier;

    CommandSender(KafkaSettings kafka, MessageSerdes serdes, PlayerNotifier notifier) {
        this.producer = new KafkaProducer<>(kafka.producer(), new StringSerializer(), serdes.commandSerializer());
        this.notifier = notifier;
    }

    void send(Command command) {
        try {
            producer.send(new ProducerRecord<>(Topics.COMMANDS, command.gameId(), command), (metadata, error) -> {
                if (error != null) {
                    failed(command, error);
                }
            });
        } catch (RuntimeException e) {
            failed(command, e);
        }
    }

    private void failed(Command command, Exception error) {
        log.warn("Could not send {} for game {}", command.getClass().getSimpleName(), command.gameId(), error);
        notifier.sendError(command.playerId(),
                new ErrorView(command.gameId(), "UNAVAILABLE", "The game server is not reachable, try again"));
    }

    @Override
    public void destroy() {
        producer.close();
    }
}
