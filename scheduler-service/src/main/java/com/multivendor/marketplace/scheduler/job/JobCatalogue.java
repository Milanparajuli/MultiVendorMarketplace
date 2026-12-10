package com.multivendor.marketplace.scheduler.job;

import com.multivendor.marketplace.shared.kernel.error.BusinessException;
import com.multivendor.marketplace.scheduler.SchedulerErrorCode;
import com.multivendor.marketplace.scheduler.config.SchedulerProperties;
import com.multivendor.marketplace.scheduler.config.SchedulerProperties.JobDefinition;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** The jobs this platform has (from configuration), by key. */
@Component
public class JobCatalogue {

    private final Map<String, JobDefinition> jobs;

    public JobCatalogue(SchedulerProperties properties) {
        this.jobs = new TreeMap<>(properties.jobs());
    }

    public JobDefinition get(String key) {
        JobDefinition job = jobs.get(key);
        if (job == null) {
            throw new BusinessException(SchedulerErrorCode.JOB_NOT_FOUND);
        }
        return job;
    }

    public boolean has(String key) {
        return jobs.containsKey(key);
    }

    public Map<String, JobDefinition> all() {
        return jobs;
    }

    public Set<String> keys() {
        return jobs.keySet();
    }
}
