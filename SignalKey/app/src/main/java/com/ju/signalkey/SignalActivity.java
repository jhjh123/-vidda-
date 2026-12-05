package com.ju.signalkey;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 自绘信号源面板。
 *
 * 数据来自 com.jamdeo.tv.service.SourceService（经 SourceManager 反射调用），
 * 点卡片直接 setCurrentInputSource 切源 —— 不依赖聚好看。
 * 源按每行 4 个排布（本机 7 个源 = 4 + 3），一屏看全，D-pad 上下左右直接走。
 */
public class SignalActivity extends Activity {

    private static final String TAG = "signalkey";
    private static final int PER_ROW = 4;

    private final Handler mHandler = new Handler();
    private LinearLayout mGrid;
    private TextView mSub;
    private List<Integer> mIds = new ArrayList<Integer>();
    private int mTries;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildShell());
        loadSources();
    }

    private View buildShell() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.BOTTOM);
        root.setBackgroundColor(Color.parseColor("#E60B1016"));
        root.setPadding(dp(40), dp(24), dp(40), dp(22));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("信号源");
        title.setTextSize(28);
        title.setTextColor(Color.WHITE);
        head.addView(title);

        mSub = new TextView(this);
        mSub.setTextSize(14);
        mSub.setTextColor(Color.parseColor("#8CF2F4F8"));
        mSub.setPadding(dp(14), 0, 0, 0);
        mSub.setText("正在读取…");
        head.addView(mSub);

        root.addView(head);

        mGrid = new LinearLayout(this);
        mGrid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(14);
        root.addView(mGrid, glp);

        return root;
    }

    private void loadSources() {
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                List<Integer> ids = TvSource.ids(SignalActivity.this);
                if (ids.isEmpty() && mTries < 12) {
                    mTries++;
                    mHandler.postDelayed(this, 200);
                    return;
                }
                if (ids.isEmpty()) {
                    Log.w(TAG, "service empty, use fallback; err=" + TvSource.lastError());
                    ids = TvSource.fallbackIds();
                    mSub.setText("服务未就绪，显示兜底列表（点按仍会尝试切源）");
                } else {
                    mSub.setText("");
                }
                mIds = ids;
                render();
            }
        });
    }

    private void render() {
        mGrid.removeAllViews();
        int cur = TvSource.current(this);

        if (mSub.getText().length() == 0) {
            mSub.setText(cur > 0
                    ? ("当前：" + TvSource.label(this, cur))
                    : (mIds.size() + " 个可用信号源"));
        }

        LinearLayout row = null;
        View firstItem = null;
        for (int i = 0; i < mIds.size(); i++) {
            if (i % PER_ROW == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.bottomMargin = dp(10);
                mGrid.addView(row, rlp);
            }
            View card = makeCard(mIds.get(i));
            if (firstItem == null) {
                firstItem = card;
            }
            row.addView(card);
        }

        if (firstItem != null) {
            final View f = firstItem;
            f.post(new Runnable() {
                @Override
                public void run() {
                    f.requestFocus();
                }
            });
        }
    }

    private View makeCard(final int id) {
        boolean isCur = (id == TvSource.current(this));
        int conn = TvSource.connectedState(this, id);

        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setFocusable(true);
        item.setFocusableInTouchMode(true);
        item.setClickable(true);
        item.setBackground(makeCardBackground(isCur));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(210), dp(124));
        lp.rightMargin = dp(10);
        item.setLayoutParams(lp);

        TextView name = new TextView(this);
        name.setText(TvSource.label(this, id));
        name.setTextSize(20);
        name.setTextColor(Color.WHITE);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER);
        item.addView(name);

        TextView state = new TextView(this);
        String s;
        if (isCur) {
            s = "当前输入";
        } else if (conn == 1) {
            s = "已连接";
        } else if (conn == 0) {
            s = "无信号";
        } else {
            s = String.valueOf(id);
        }
        state.setText(s);
        state.setTextSize(12);
        state.setTextColor(isCur ? Color.parseColor("#FFCC66") : Color.parseColor("#8CFFFFFF"));
        state.setPadding(0, dp(8), 0, 0);
        item.addView(state);

        item.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doSwitch(id);
            }
        });

        return item;
    }

    private StateListDrawable makeCardBackground(boolean isCur) {
        StateListDrawable d = new StateListDrawable();
        GradientDrawable focus = new GradientDrawable();
        focus.setColor(Color.parseColor("#3DFFFFFF"));
        focus.setCornerRadius(dp(10));
        focus.setStroke(dp(3), Color.WHITE);
        GradientDrawable normal = new GradientDrawable();
        normal.setColor(Color.parseColor("#14FFFFFF"));
        normal.setCornerRadius(dp(10));
        normal.setStroke(dp(isCur ? 2 : 1), isCur ? Color.parseColor("#FFCC66") : Color.parseColor("#33FFFFFF"));
        d.addState(new int[]{android.R.attr.state_focused}, focus);
        d.addState(new int[]{android.R.attr.state_pressed}, focus);
        d.addState(new int[]{}, normal);
        return d;
    }

    private void doSwitch(final int id) {
        final String nm = TvSource.label(this, id);
        // 切源是跨进程调用，放后台线程，避免卡面板。
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = TvSource.switchTo(SignalActivity.this, id);
                Log.i(TAG, "switch to " + id + " -> " + ok + (ok ? "" : (" / " + TvSource.lastError())));
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (ok) {
                            Toast.makeText(SignalActivity.this, "已切换到 " + nm, Toast.LENGTH_SHORT).show();
                            mHandler.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    finish();
                                }
                            }, 300);
                        } else {
                            Toast.makeText(SignalActivity.this, "切换失败：" + TvSource.lastError(),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        }).start();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
