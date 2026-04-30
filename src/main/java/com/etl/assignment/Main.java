package com.etl.assignment;

import com.etl.assignment.config.AppConfig;
import com.etl.assignment.pipeline.LoadPipeline;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

public class Main {

    private static final Logger log = LoggerFactory.getLogger(Main.class);

    public static void main(String[] args) {
        if (args.length < 1) {
            System.err.println("Usage: csv-product-data-loader <path-to-csv>");
            System.exit(1);
        }
        String csvPath = args[0];

        try (var context = new AnnotationConfigApplicationContext(AppConfig.class)) {
            context.getBean(LoadPipeline.class).run(csvPath);
        } catch (Exception e) {
            log.error("Pipeline failed", e);
            System.exit(1);
        }
    }
}
