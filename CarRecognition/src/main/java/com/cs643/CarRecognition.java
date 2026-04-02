package com.cs643;

import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.rekognition.RekognitionClient;
import software.amazon.awssdk.services.rekognition.model.*;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

public class CarRecognition {

    private static final String BUCKET_NAME = "cs643-njit-project1";
    private static final Region REGION = Region.US_EAST_1;
    private static final int NUM_IMAGES = 10;
    private static final float CONFIDENCE_THRESHOLD = 80.0f;

    public static void main(String[] args) {
        // Pass the SQS queue URL as a command-line argument:
        //   java -jar CarRecognition.jar https://sqs.us-east-1.amazonaws.com/ACCOUNT_ID/QUEUE_NAME
        if (args.length < 1) {
            System.err.println("Usage: java -jar CarRecognition.jar <SQS_QUEUE_URL>");
            System.exit(1);
        }
        String queueUrl = args[0];

        RekognitionClient rekognition = RekognitionClient.builder().region(REGION).build();
        SqsClient sqs = SqsClient.builder().region(REGION).build();
        S3Client s3 = S3Client.builder().region(REGION).build();

        try {
            for (int i = 1; i <= NUM_IMAGES; i++) {
                String imageKey = i + ".jpg";
                System.out.println("Processing " + imageKey + "...");

                try {
                    byte[] imageBytes = s3.getObjectAsBytes(
                        GetObjectRequest.builder()
                            .bucket(BUCKET_NAME)
                            .key(imageKey)
                            .build()
                    ).asByteArray();

                    DetectLabelsResponse response = rekognition.detectLabels(
                        DetectLabelsRequest.builder()
                            .image(Image.builder()
                                .bytes(SdkBytes.fromByteArray(imageBytes))
                                .build())
                            .minConfidence(CONFIDENCE_THRESHOLD)
                            .build()
                    );

                    boolean hasCar = response.labels().stream()
                        .anyMatch(label ->
                            label.name().equalsIgnoreCase("Car") &&
                            label.confidence() >= CONFIDENCE_THRESHOLD
                        );

                    if (hasCar) {
                        System.out.println("  Car detected in " + imageKey + " — sending to SQS.");
                        sqs.sendMessage(SendMessageRequest.builder()
                            .queueUrl(queueUrl)
                            .messageBody(imageKey)
                            .build());
                    } else {
                        System.out.println("  No car in " + imageKey + ", skipping.");
                    }

                } catch (Exception e) {
                    System.err.println("  Error processing " + imageKey + ": " + e.getMessage());
                }
            }
        } finally {
            // Always send the termination signal, even if errors occurred above
            System.out.println("Sending termination signal (-1) to SQS.");
            sqs.sendMessage(SendMessageRequest.builder()
                .queueUrl(queueUrl)
                .messageBody("-1")
                .build());

            rekognition.close();
            sqs.close();
            s3.close();
        }

        System.out.println("Instance A done.");
    }
}
