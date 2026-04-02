# CS 643 Project 1 — AWS Image Recognition Pipeline

## Architecture

- **Instance A** (`CarRecognition`): reads images 1–10 from S3, detects cars via Rekognition, sends image indexes to SQS
- **Instance B** (`TextRecognition`): polls SQS, runs text detection on each image, writes results to `output.txt`
- Both instances run in parallel. Instance A sends `-1` to SQS when done.

---

## Step 1 — Start Your Learner Lab Session

1. Log into Canvas → Modules → Learner Lab → **Start Lab**
2. Click the **AWS** link to open the AWS Console
3. Click **AWS Details** → **AWS CLI** → copy the three credential lines:
   ```
   aws_access_key_id = ...
   aws_secret_access_key = ...
   aws_session_token = ...
   ```
   You will need these on each EC2 instance later.

---

## Step 2 — Create an SQS Queue

1. In the AWS Console, go to **SQS** → **Create queue**
2. Type: **Standard**
3. Name: `car-index-queue`
4. Leave all other settings as default → **Create Queue**
5. Copy the **Queue URL** (looks like `https://sqs.us-east-1.amazonaws.com/123456789/car-index-queue`) — you'll need it when running the apps.

---

## Step 3 — Launch Two EC2 Instances

Do this twice (once for Instance A, once for Instance B):

1. Go to **EC2** → **Launch Instance**
2. Name: `InstanceA` (or `InstanceB` for the second)
3. AMI: **Amazon Linux 2** (free tier eligible)
4. Instance type: `t2.micro`
5. Key pair: select **vockey** (already exists in your account)
6. Security Group — create a new one with these inbound rules only:

   | Type  | Port | Source |
   |-------|------|--------|
   | SSH   | 22   | My IP  |
   | HTTP  | 80   | My IP  |
   | HTTPS | 443  | My IP  |

7. Click **Launch Instance**

Repeat for the second instance.

---

## Step 4 — Build the JAR Files (on your local machine)

Make sure you have Java 11+ and Maven installed.

```bash
# Build Instance A
cd CarRecognition
mvn clean package -q
# Output: target/CarRecognition-1.0-SNAPSHOT.jar

# Build Instance B
cd ../TextRecognition
mvn clean package -q
# Output: target/TextRecognition-1.0-SNAPSHOT.jar
```

---

## Step 5 — Copy JARs to EC2 Instances

Replace `<IP_A>` and `<IP_B>` with your instances' public IPs (found in the EC2 dashboard).

```bash
# Copy Instance A's JAR
scp -i labsuser.pem CarRecognition/target/CarRecognition-1.0-SNAPSHOT.jar \
    ec2-user@<IP_A>:~/CarRecognition.jar

# Copy Instance B's JAR
scp -i labsuser.pem TextRecognition/target/TextRecognition-1.0-SNAPSHOT.jar \
    ec2-user@<IP_B>:~/TextRecognition.jar
```

---

## Step 6 — Configure AWS Credentials on Each Instance

SSH into each instance and paste your temporary credentials:

```bash
# SSH into Instance A
ssh -i labsuser.pem ec2-user@<IP_A>

# Then on the instance:
mkdir -p ~/.aws
cat > ~/.aws/credentials << 'EOF'
[default]
aws_access_key_id=<YOUR_ACCESS_KEY_ID>
aws_secret_access_key=<YOUR_SECRET_ACCESS_KEY>
aws_session_token=<YOUR_SESSION_TOKEN>
EOF

cat > ~/.aws/config << 'EOF'
[default]
region = us-east-1
EOF
```

Repeat for Instance B (`ssh -i labsuser.pem ec2-user@<IP_B>`).

> **Note:** These credentials expire when your Learner Lab session ends. Redo this step each new session.

---

## Step 7 — Install Java on Each Instance

```bash
sudo yum install -y java-11-amazon-corretto
java -version   # should print 11.x
```

---

## Step 8 — Run the Pipeline

Start both instances in any order — the application handles either case correctly.

```bash
# On Instance B
java -jar TextRecognition.jar "https://sqs.us-east-1.amazonaws.com/ACCOUNT_ID/car-index-queue"
```

```bash
# On Instance A
java -jar CarRecognition.jar "https://sqs.us-east-1.amazonaws.com/ACCOUNT_ID/car-index-queue"
```

Replace the queue URL with the one you copied in Step 2.

---

## Step 9 — View Results

When Instance B finishes, view the output:

```bash
# On Instance B
cat output.txt
```

Each line will show an image index and the text found in it:
```
2.jpg: STOP | NO PARKING
5.jpg: SPEED LIMIT 35
```

---

## Step 10 — Cleanup

**Terminate your instances when done** to avoid consuming your Learner Lab credits.

1. EC2 → Instances → select both → **Instance State** → **Terminate**

---

## Troubleshooting

| Problem | Fix |
|---|---|
| `Unable to load credentials` | Re-paste `~/.aws/credentials` — they expire each session |
| `SQS: Access Denied` | Check credentials include `aws_session_token` |
| `Connection refused` on SCP/SSH | Check Security Group source is set to **My IP** (your IP may have changed) |
| Instance B exits immediately | Make sure you start B before A, or check the queue URL is correct |
