package ru.clinic.repairs.notify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import ru.clinic.repairs.notify.NotifyMessages.NotifyRequest;
import ru.clinic.repairs.notify.NotifyMessages.NotifyResponse;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Память процесса, не база. После перезапуска принятые ключи пропадают.
 * Первый заход с новым ключом специально спит дольше таймаута клиента.
 */
@Service
public class NotifyService {

    private static final Logger log = LoggerFactory.getLogger(NotifyService.class);

    private final NotifyProperties properties;
    private final ConcurrentHashMap<String, Boolean> accepted = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicInteger> arrivals = new ConcurrentHashMap<>();

    public NotifyService(NotifyProperties properties) {
        this.properties = properties;
    }

    public NotifyResponse accept(String key, NotifyRequest request) {
        if (accepted.containsKey(key)) {
            return new NotifyResponse("ACCEPTED", true);
        }
        int arrival = arrivals.computeIfAbsent(key, ignored -> new AtomicInteger()).incrementAndGet();
        if (arrival == 1 && !properties.firstDelay().isZero()) {
            try {
                Thread.sleep(properties.firstDelay().toMillis());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
        if (accepted.putIfAbsent(key, Boolean.TRUE) != null) {
            log.info("долгий вызов опоздал, уведомление уже принято повтором, ключ {}", key);
            return new NotifyResponse("ACCEPTED", true);
        }
        log.info("уведомление принято, ключ {}, оборудование {}", key, request.equipment());
        return new NotifyResponse("ACCEPTED", false);
    }
}
