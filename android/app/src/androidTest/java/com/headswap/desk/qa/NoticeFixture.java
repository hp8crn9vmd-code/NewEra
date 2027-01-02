package com.headswap.desk.qa;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** A messenger that is never opened: its notifications, its call, and a file that says what reached it. Made-up names only. */
public final class NoticeFixture extends BroadcastReceiver {
    private static final String CHANNEL = "qa-notices", CALL = "qa-notices-call";

    @Override public void onReceive(Context context, Intent intent) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        for (String id : new String[]{CHANNEL, CALL}) {
            NotificationChannel channel = new NotificationChannel(id, id, NotificationManager.IMPORTANCE_HIGH);
            channel.setSound(null, null);
            manager.createNotificationChannel(channel);
        }
        switch (String.valueOf(intent.getStringExtra("do"))) {
            case "message" -> message(context, manager, 61, "Sam Test", "Shall we meet at seven?");
            case "second" -> message(context, manager, 62, "Alex Test", "The parcel is here");
            case "reply" -> {
                Bundle said = RemoteInput.getResultsFromIntent(intent);
                write(context, "notice-reply.txt", said == null ? "nothing" : String.valueOf(said.getCharSequence("words")));
                message(context, manager, 61, "Sam Test", "Shall we meet at seven?");
            }
            case "ring" -> call(context, manager, Notification.CallStyle.forIncomingCall(person("Robin Test"), todo(context, 71, "decline"), todo(context, 72, "answer")), 0);
            case "answer" -> {
                write(context, "notice-call.txt", "answer");
                call(context, manager, Notification.CallStyle.forOngoingCall(person("Robin Test"), todo(context, 73, "end")), System.currentTimeMillis());
            }
            case "decline", "end" -> { write(context, "notice-call.txt", intent.getStringExtra("do")); manager.cancel(63); }
            case "clear" -> manager.cancelAll();
            default -> { }
        }
    }

    private static Person person(String name) { return new Person.Builder().setName(name).setImportant(true).build(); }

    private static PendingIntent todo(Context context, int code, String what) {
        return PendingIntent.getBroadcast(context, code, new Intent(context, NoticeFixture.class).putExtra("do", what),
                PendingIntent.FLAG_UPDATE_CURRENT | (what.equals("reply") ? PendingIntent.FLAG_MUTABLE : PendingIntent.FLAG_IMMUTABLE));
    }

    private static PendingIntent page(Context context) {
        return PendingIntent.getActivity(context, 74, new Intent(context, Page.class).putExtra("meant", true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void message(Context context, NotificationManager manager, int id, String who, String text) {
        RemoteInput words = new RemoteInput.Builder("words").setLabel("Reply").setChoices(new CharSequence[]{"At seven"}).build();
        manager.notify(id, new Notification.Builder(context, CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_email)
                .setCategory(Notification.CATEGORY_MESSAGE).setContentTitle(who).setContentText(text)
                .setStyle(new Notification.MessagingStyle(person("Me")).addMessage(text, System.currentTimeMillis(), person(who)))
                .addAction(new Notification.Action.Builder(null, "Reply", todo(context, 70, "reply")).addRemoteInput(words).build())
                .setContentIntent(page(context)).setAutoCancel(true).build());
    }

    private static void call(Context context, NotificationManager manager, Notification.CallStyle style, long since) {
        Notification.Builder next = new Notification.Builder(context, CALL).setSmallIcon(android.R.drawable.sym_action_call)
                .setCategory(Notification.CATEGORY_CALL).setStyle(style).setOngoing(true).setContentIntent(page(context))
                .setFullScreenIntent(page(context), since == 0);
        if (since > 0) next.setWhen(since).setShowWhen(true).setUsesChronometer(true);
        manager.notify(63, next.build());
    }

    private static void write(Context context, String file, String text) {
        try (FileOutputStream out = context.openFileOutput(file, Context.MODE_PRIVATE)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException error) { throw new IllegalStateException(error); }
    }

    /** The app behind the notifications. Only its page for a notification writes where it stands. */
    public static final class Page extends Activity {
        @Override public void onCreate(Bundle state) {
            super.onCreate(state);
            TextView text = new TextView(this);
            text.setTextSize(32);
            setContentView(text);
            show(getIntent());
        }
        @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); show(intent); }
        private void show(Intent intent) {
            boolean meant = intent.getBooleanExtra("meant", false);
            ((TextView) ((android.view.ViewGroup) findViewById(android.R.id.content)).getChildAt(0)).setText(meant ? "The conversation" : "The first page");
            if (meant) write(this, "notice-page.txt", "page display=" + getDisplay().getDisplayId());
        }
    }
}
