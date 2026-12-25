const admin = require("firebase-admin");
const path = require("path");

const serviceAccountPath = process.env.SERVICE_ACCOUNT;
if (!serviceAccountPath) {
  console.error("SERVICE_ACCOUNT path is required");
  process.exit(1);
}

const serviceAccount = require(path.resolve(serviceAccountPath));
admin.initializeApp({
  credential: admin.credential.cert(serviceAccount)
});

async function main() {
  const tag = process.env.RELEASE_TAG || "";
  const version = process.env.APP_VERSION || tag.replace(/^v/i, "") || "baru";
  const label = tag || ("v" + version);
  const customTitle = (process.env.PUSH_TITLE || "").trim();
  const customBody = (process.env.PUSH_BODY || "").trim();
  const title = customTitle || `LIGHT-Flow ${label} tersedia / is available`;
  const body = customBody || "Update baru udah rilis — buka app buat cek & download. New update is out — open the app to check & download.";
  const message = {
    topic: "updates",
    notification: { title, body },
    data: {
      type: "update",
      version: String(version),
      tag: String(tag),
      title,
      body
    },
    android: {
      priority: "high",
      notification: {
        channelId: "flow_updates",
        color: "#22D3EE",
        sound: "default"
      }
    }
  };
  const id = await admin.messaging().send(message);
  console.log("FCM update notification sent to topic 'updates':", id);
}

main().catch((err) => {
  console.error("Failed to send FCM notification:", err);
  process.exit(1);
});
