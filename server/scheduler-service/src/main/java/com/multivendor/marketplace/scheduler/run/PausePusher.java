package com.multivendor.marketplace.scheduler.run;

import com.multivendor.marketplace.shared.kernel.tenant.TenantContext;
import com.multivendor.marketplace.scheduler.client.ServiceJobsClient;
import com.multivendor.marketplace.scheduler.config.ClientsConfig.JobClients;
import com.multivendor.marketplace.scheduler.job.JobCatalogue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Tells each owning service which of its jobs are paused for which marketplace (a pause for one marketplace, or
 * everywhere), so its fallback never runs a job the super-admin stopped. Retried until the service has it.
 */
@Component
public class PausePusher {

    private static final Logger log = LoggerFactory.getLogger(PausePusher.class);

    private final JobCatalogue catalogue;
    private final JobClients clients;
    private final JdbcClient jdbc;

    public PausePusher(JobCatalogue catalogue, JobClients clients, JdbcClient jdbc) {
        this.catalogue = catalogue;
        this.clients = clients;
        this.jdbc = jdbc;
    }

    private record Pending(UUID tenantId, String jobKey, boolean paused, String reason) {
    }

    @Scheduled(fixedDelayString = "${mvm.scheduler.push-every:15s}", initialDelayString = "${mvm.scheduler.push-every:15s}")
    public void push() {
        List<Pending> pending = jdbc.sql("""
                        select tj.tenant_id, tj.job_key, (tj.paused or p.job_key is not null) as paused,
                               coalesce(tj.pause_reason, p.reason) as reason
                        from tenant_jobs tj join marketplaces m on m.tenant_id = tj.tenant_id
                        left join job_pauses p on p.job_key = tj.job_key
                        where m.status in ('ACTIVE', 'OVERDUE', 'SUSPENDED')
                          and tj.pushed_pause is distinct from (tj.paused or p.job_key is not null)
                        limit 200""")
                .query((rs, i) -> new Pending(rs.getObject(1, UUID.class), rs.getString(2), rs.getBoolean(3), rs.getString(4))).list();
        for (Pending p : pending) {
            if (!catalogue.has(p.jobKey())) {
                continue;
            }
            ServiceJobsClient client = clients.byService().get(catalogue.get(p.jobKey()).service());
            try {
                TenantContext.run(p.tenantId().toString(), () -> client.pause(p.jobKey(), new ServiceJobsClient.PauseRequest(p.paused(), p.reason())));
                jdbc.sql("update tenant_jobs set pushed_pause = :p where tenant_id = :t and job_key = :k")
                        .param("p", p.paused()).param("t", p.tenantId()).param("k", p.jobKey()).update();
            } catch (RuntimeException ex) {
                log.debug("Could not tell {} about the pause of {} for {}; retrying later", catalogue.get(p.jobKey()).service(), p.jobKey(),
                        p.tenantId(), ex);
            }
        }
    }
}
