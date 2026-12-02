package com.hawkins.gallery.observability;

import com.hawkins.gallery.service.AssetService.DirectoryIndexResult;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.EnableAspectJAutoProxy;

/** Application-specific metrics use fixed tags, never paths or asset identifiers. */
@Aspect
@Configuration(proxyBeanMethods = false)
@EnableAspectJAutoProxy(proxyTargetClass = true)
public class GalleryMetrics {
    private final MeterRegistry registry;

    public GalleryMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    @Around("execution(* com.hawkins.gallery.service.AssetService.indexDirectory(..))")
    public Object indexDirectory(ProceedingJoinPoint invocation) throws Throwable {
        Timer.Sample sample = Timer.start(registry);
        String outcome = "error";
        try {
            DirectoryIndexResult result = (DirectoryIndexResult) invocation.proceed();
            registry.counter("gallery.indexing.assets", "outcome", "indexed").increment(result.indexed());
            registry.counter("gallery.indexing.assets", "outcome", "skipped").increment(result.skipped());
            registry.counter("gallery.indexing.assets", "outcome", "failed").increment(result.failed());
            outcome = result.failed() == 0 ? "success" : "partial";
            return result;
        } finally {
            sample.stop(registry.timer("gallery.indexing.duration", "outcome", outcome));
        }
    }
}
