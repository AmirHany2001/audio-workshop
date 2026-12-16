package com.split.editing;

import java.net.InetAddress;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Who is taking jobs: "&lt;hostname&gt;-&lt;boot id&gt;". The boot id is new at every start, so a job locked by a previous
 * run of the app is recognisable (recovery, S1-21). At most 60 characters: it is stored in edit_jobs.locked_by.
 */
@Component
public class WorkerIdentity {

    private final String id;

    public WorkerIdentity() {
        String host;
        try {
            host = InetAddress.getLocalHost().getHostName();
        } catch (Exception e) {
            host = "host";
        }
        String boot = UUID.randomUUID().toString().substring(0, 8);
        String safeHost = host.length() > 40 ? host.substring(0, 40) : host;
        this.id = safeHost + "-" + boot;
    }

    public String id() {
        return id;
    }
}
