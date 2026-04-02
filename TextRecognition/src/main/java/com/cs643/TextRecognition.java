package com.cs643;

import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.rekognition.RekognitionClient;
import software.amazon.awssdk.services.rekognition.model.*;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.*;

import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class TextRecognition {

    private static final String BUCKET_NAME = "cs643-njit-project1";
    private static final Region REGION = Region.US_EAST_1;
    private static final float CONFIDENCE_THRESHOLD = 80.0f;
    private static final String OUTPUT_FILE = "output.txt";

    public static void main(String[] args) throws IOException {
        // Pass the SQS queue URL as a command-line argument:
        //   java -jar TextRecognition.jar https://sqs.us-east-1.amazonaws.com/ACCOUNT_ID/QUEUE_NAME
        if (args.length < 1) {
            System.err.println("Usage: java -jar TextRecognition.jar <SQS_QUEUE_URL>");
            System.exit(1);
        }
        String queueUrl = args[0];

        RekognitionClient rekognition = RekognitionClient.builder().region(REGION).build();
        SqsClient sqs = SqsClient.builder().region(REGION).build();
        S3Client s3 = S3Client.builder().region(REGION).build();

        // Use LinkedHashMap to preserve insertion order in the output file
        Map<String, String> results = new LinkedHashMap<>();

        System.out.println("Instance B started — polling SQS for image indexes...");

        boolean done = false;
        while (!done) {
            // Long-poll SQS: waits up to 20 seconds for a message before returning empty
            List<Message> messages = sqs.receiveMessage(
                ReceiveMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .maxNumberOfMessages(1)
                    .waitTimeSeconds(20)
                    .build()
            ).messages();

            for (Message message : messages) {
                String imageIndex = message.body();
                System.out.println("Received: " + imageIndex);

                // Always delete the message from the queue first to avoid reprocessing
                sqs.deleteMessage(DeleteMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .receiptHandle(message.receiptHandle())
                    .build());

                if ("-1".equals(imageIndex)) {
                    System.out.println("Received termination signal. Instance A is done.");
                    done = true;
                    break;
                }

                try {
                    byte[] imageBytes = s3.getObjectAsBytes(
                        GetObjectRequest.builder()
                            .bucket(BUCKET_NAME)
                            .key(imageIndex)
                            .build()
                    ).asByteArray();

                    DetectTextResponse response = rekognition.detectText(
                        DetectTextRequest.builder()
                            .image(Image.builder()
                                .bytes(SdkBytes.fromByteArray(imageBytes))
                                .build())
                            .build()
                    );

                    // Collect only LINE-level detections above the confidence threshold
                    List<String> detectedLines = response.textDetections().stream()
                        .filter(t ->
                            t.type() == TextTypes.LINE &&
                            t.confidence() >= CONFIDENCE_THRESHOLD
                        )
                        .map(TextDetection::detectedText)
                        .collect(Collectors.toList());

                    if (!detectedLines.isEmpty()) {
                        String textOutput = String.join(" | ", detectedLines);
                        results.put(imageIndex, textOutput);
                        System.out.println("  Text found in " + imageIndex + ": " + textOutput);
                    } else {
                        System.out.println("  No text found in " + imageIndex + ".");
                    }

                } catch (Exception e) {
                    System.err.println("  Error processing " + imageIndex + ": " + e.getMessage());
                }
            }
        }

        // Write results to output.txt
        try (PrintWriter writer = new PrintWriter(new FileWriter(OUTPUT_FILE))) {
            if (results.isEmpty()) {
                writer.println("No images found with both cars and text.");
            } else {
                for (Map.Entry<String, String> entry : results.entrySet()) {
                    writer.println(entry.getKey() + ": " + entry.getValue());
                }
            }
        }

        System.out.println("\nDone. Images with both cars and text: " + results.keySet());
        System.out.println("Results written to " + OUTPUT_FILE);

        rekognition.close();
        sqs.close();
        s3.close();
    }
}
