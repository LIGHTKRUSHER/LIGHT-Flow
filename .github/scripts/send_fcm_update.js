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

const TOPIC = "flow_updates";

async function main() {
  const tag = process.env.RELEASE_TAG || "";
  const rawVersion = process.env.APP_VERSION || tag.replace(/^v/i, "") || "";
  const plainVersion = String(rawVersion).replace(/^v/i, "");
  const label = tag || (plainVersion ? `v${plainVersion}` : "baru");
  const customTitle = (process.env.PUSH_TITLE || "").trim();
  const customBody = (process.env.PUSH_BODY || "").trim();
  const useCustom = customTitle.length > 0 || customBody.length > 0;

  const defaultTitleId = `LIGHT-Flow ${label} tersedia`;
  const defaultTitleEn = `LIGHT-Flow ${label} is available`;
  const defaultBodyId = "Update baru udah rilis — buka app buat cek & download.";
  const defaultBodyEn = "A new update is out — open the app to check & download.";

  const androidNotification = {
    channelId: "flow_updates",
    color: "#22D3EE",
    sound: "default"
  };
  const data = {
    type: "update",
    version: String(plainVersion),
    tag: String(tag)
  };

  if (useCustom) {
    const title = customTitle || defaultTitleEn;
    const body = customBody || defaultBodyEn;
    androidNotification.title = title;
    androidNotification.body = body;
    data.title = title;
    data.body = body;
  } else {
    // Background notifications are rendered by Android from the app's own
    // string resources (values = English, values-in = Indonesian), so the
    // text follows the phone's system language. data.* is the foreground fallback.
    androidNotification.titleLocKey = "push_update_title";
    androidNotification.titleLocArgs = [label];
    androidNotification.bodyLocKey = "push_update_body";
    data.title_id = defaultTitleId;
    data.title_en = defaultTitleEn;
    data.body_id = defaultBodyId;
    data.body_en = defaultBodyEn;
    data.title = defaultTitleEn;
    data.body = defaultBodyEn;
  }

  const message = {
    topic: TOPIC,
    data,
    android: {
      priority: "high",
      notification: androidNotification
    }
  };
  const id = await admin.messaging().send(message);
  console.log(`FCM notification sent to topic '${TOPIC}':`, id);
}

main().catch((err) => {
  console.error("Failed to send FCM notification:", err);
  process.exit(1);
});
