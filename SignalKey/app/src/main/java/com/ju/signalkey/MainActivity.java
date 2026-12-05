package com.ju.signalkey;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

public class MainActivity extends Activity {

    private TextView mStatus;
    private final Handler mHandler = new Handler();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#F2101418"));
        int p = dp(36);
        root.setPadding(p, p, p, p);

        TextView title = new TextView(this);
        title.setText("信号源");
        title.setTextColor(Color.WHITE);
        title.setTextSize(30);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setTextSize(13);
        sub.setTextColor(Color.parseColor("#99FFFFFF"));
        sub.setPadding(0, dp(6), 0, dp(14));
        sub.setText("直连系统 TV 服务切源状态并拉起系统 LiveTV 出画，不依赖聚好看。"
                + "遥控器「信号源」键由本项目接管：系统发 PANEL_EVENT → 本应用弹面板。");
        root.addView(sub);

        mStatus = new TextView(this);
        mStatus.setTextColor(Color.parseColor("#CCFFFFFF"));
        mStatus.setTextSize(14);
        mStatus.setLineSpacing(dp(4), 1f);
        root.addView(mStatus);

        addButton(root, "打开信号源面板", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SignalActivity.class));
            }
        });

        addButton(root, "刷新状态", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshStatus();
                Toast.makeText(MainActivity.this, "已刷新", Toast.LENGTH_SHORT).show();
            }
        });

        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);
        refreshStatus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        mHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                refreshStatus();
            }
        }, 300);
    }

    private void addButton(LinearLayout parent, String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        lp.topMargin = dp(10);
        parent.addView(b, lp);
    }

    private void refreshStatus() {
        StringBuilder sb = new StringBuilder();
        sb.append("Android ").append(Build.VERSION.RELEASE)
          .append("  (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("ro.product.vidaa.version = ").append(orDash(PanelLauncher.vidaaVersion())).append("\n\n");

        boolean ready = TvSource.ensure(this);
        sb.append("SourceManager：").append(ready ? "已创建" : "失败 " + TvSource.initError()).append("\n");

        List<Integer> ids = TvSource.ids(this);
        sb.append("getInputSources()：").append(ids.size()).append(" 个\n");
        int cur = TvSource.current(this);
        if (!ids.isEmpty()) {
            for (Integer id : ids) {
                sb.append("  · ").append(TvSource.label(this, id))
                  .append("   id=").append(id)
                  .append((id == cur ? "   [当前]" : "")).append("\n");
            }
        } else if (TvSource.lastError().length() > 0) {
            sb.append("  lastError: ").append(TvSource.lastError()).append("\n");
        }
        if (cur > 0) {
            sb.append("当前输入：").append(TvSource.label(this, cur)).append(" (").append(cur).append(")\n");
        }
        mStatus.setText(sb.toString());
    }

    private String orDash(String s) {
        return s == null || s.length() == 0 ? "(空)" : s;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
