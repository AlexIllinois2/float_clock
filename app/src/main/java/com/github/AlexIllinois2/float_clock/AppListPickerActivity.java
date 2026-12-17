package com.github.AlexIllinois2.float_clock;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.github.AlexIllinois2.float_clock.util.LogUtil;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 黑/白名单应用选择二级页面：
 * - 已安装应用列表多选（含图标、应用名、包名）；
 * - 可切换是否展示系统应用（已选中的应用不受该限制，始终置顶展示）；
 * - 搜索为模糊搜索：应用名 / 包名混合匹配，不区分大小写；
 * - 保存后通过 setResult 返回选中包名列表。
 */
public class AppListPickerActivity extends Activity {
    public static final String EXTRA_IS_BLACKLIST = "is_blacklist";
    public static final String EXTRA_SELECTED = "selected";

    private RecyclerView mList;
    private AppAdapter mAdapter;
    private EditText mEtSearch;
    private MaterialSwitch mStShowSystem;
    private TextView mTvCount;
    private TextView mTvEmpty;
    private MaterialButton mBtnSave;

    private final List<AppInfo> mAllApps = new ArrayList<>();
    private final LinkedHashSet<String> mSelected = new LinkedHashSet<>();
    private boolean mShowSystem = false;

    private static class AppInfo {
        String pkg;
        String label;
        Drawable icon;
        boolean system;
    }

    private static class Header {
        final String text;

        Header(String text) {
            this.text = text;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_app_picker);

        boolean isBlacklist = getIntent().getBooleanExtra(EXTRA_IS_BLACKLIST, true);

        ArrayList<String> selected = getIntent().getStringArrayListExtra(EXTRA_SELECTED);
        if (selected != null) {
            mSelected.addAll(selected);
        }

        com.google.android.material.appbar.MaterialToolbar toolbar =
                (com.google.android.material.appbar.MaterialToolbar) findViewById(R.id.toolbar);
        toolbar.setTitle(getString(isBlacklist
                ? R.string.app_picker_title_blacklist
                : R.string.app_picker_title_whitelist));
        toolbar.setNavigationOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        mEtSearch = (EditText) findViewById(R.id.et_search);
        mEtSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                refilter();
            }
        });

        mStShowSystem = (MaterialSwitch) findViewById(R.id.st_show_system);
        mStShowSystem.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                mShowSystem = isChecked;
                refilter();
            }
        });
        // 点击整行文字也能切换开关
        findViewById(R.id.row_show_system).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mStShowSystem.toggle();
            }
        });

        mTvCount = (TextView) findViewById(R.id.tv_selected_count);
        mTvEmpty = (TextView) findViewById(R.id.tv_empty);
        mBtnSave = (MaterialButton) findViewById(R.id.btn_save);
        mBtnSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveAndFinish();
            }
        });

        mList = (RecyclerView) findViewById(R.id.list_apps);
        mList.setLayoutManager(new LinearLayoutManager(this));
        mAdapter = new AppAdapter();
        mList.setAdapter(mAdapter);

        refilter();
        loadApps();
    }

    private void loadApps() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AppInfo> apps = new ArrayList<>();
                PackageManager pm = getPackageManager();
                List<ApplicationInfo> installed;
                try {
                    installed = pm.getInstalledApplications(0);
                } catch (Throwable t) {
                    LogUtil.e("getInstalledApplications " + t.getMessage());
                    installed = new ArrayList<>();
                }
                for (ApplicationInfo ai : installed) {
                    AppInfo info = new AppInfo();
                    info.pkg = ai.packageName;
                    try {
                        info.label = pm.getApplicationLabel(ai).toString();
                    } catch (Throwable t) {
                        info.label = ai.packageName;
                    }
                    try {
                        info.icon = pm.getApplicationIcon(ai);
                    } catch (Throwable t) {
                        info.icon = null;
                    }
                    info.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                            || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
                    apps.add(info);
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        mAllApps.clear();
                        mAllApps.addAll(apps);
                        refilter();
                    }
                });
            }
        }).start();
    }

    /** 模糊匹配：应用名或包名，包含即命中，不区分大小写 */
    private static boolean matches(AppInfo app, String query) {
        return app.label.toLowerCase().contains(query)
                || app.pkg.toLowerCase().contains(query);
    }

    /**
     * 重建展示列表：
     * - 已选中应用（含已卸载但仍被选中的包名，可正常取消勾选）始终置顶；
     * - 其余应用按"显示系统应用"开关与搜索词过滤，应用名排序。
     */
    private void refilter() {
        String query = mEtSearch.getText().toString().trim().toLowerCase();

        List<AppInfo> selectedApps = new ArrayList<>();
        for (String pkg : mSelected) {
            AppInfo found = null;
            for (AppInfo app : mAllApps) {
                if (app.pkg.equals(pkg)) {
                    found = app;
                    break;
                }
            }
            if (found != null) {
                selectedApps.add(found);
            } else {
                // 名单里存了但列表里没有（如已卸载），保留条目以便取消选择
                AppInfo ghost = new AppInfo();
                ghost.pkg = pkg;
                ghost.label = pkg;
                ghost.system = false;
                try {
                    ghost.icon = getPackageManager().getApplicationIcon(pkg);
                } catch (Throwable t) {
                    ghost.icon = null;
                }
                selectedApps.add(ghost);
            }
        }

        List<AppInfo> otherApps = new ArrayList<>();
        for (AppInfo app : mAllApps) {
            if (mSelected.contains(app.pkg)) {
                continue;
            }
            if (!mShowSystem && app.system) {
                continue;
            }
            if (!query.isEmpty() && !matches(app, query)) {
                continue;
            }
            otherApps.add(app);
        }

        Comparator<AppInfo> byLabel = new Comparator<AppInfo>() {
            final Collator collator = Collator.getInstance();

            @Override
            public int compare(AppInfo a, AppInfo b) {
                return collator.compare(a.label, b.label);
            }
        };
        Collections.sort(selectedApps, byLabel);
        Collections.sort(otherApps, byLabel);

        mAdapter.items.clear();
        mAdapter.items.add(new Header(getString(R.string.app_picker_header_selected, selectedApps.size())));
        mAdapter.items.addAll(selectedApps);
        mAdapter.items.add(new Header(getString(R.string.app_picker_header_all, otherApps.size())));
        mAdapter.items.addAll(otherApps);
        mAdapter.notifyDataSetChanged();

        mList.setVisibility(selectedApps.isEmpty() && otherApps.isEmpty() ? View.GONE : View.VISIBLE);
        mTvEmpty.setVisibility(selectedApps.isEmpty() && otherApps.isEmpty() ? View.VISIBLE : View.GONE);
        mTvCount.setText(getString(R.string.app_picker_selected_count, mSelected.size()));
    }

    private void toggleSelection(String pkg) {
        if (!mSelected.remove(pkg)) {
            mSelected.add(pkg);
        }
        refilter();
    }

    private void saveAndFinish() {
        Intent data = new Intent();
        data.putStringArrayListExtra(EXTRA_SELECTED, new ArrayList<>(mSelected));
        setResult(RESULT_OK, data);
        finish();
    }

    private class AppAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        final List<Object> items = new ArrayList<>();

        private static final int TYPE_HEADER = 0;
        private static final int TYPE_APP = 1;

        @Override
        public int getItemViewType(int position) {
            return items.get(position) instanceof Header ? TYPE_HEADER : TYPE_APP;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_HEADER) {
                return new HeaderViewHolder(inflater.inflate(
                        R.layout.item_app_picker_header, parent, false));
            }
            return new AppViewHolder(inflater.inflate(
                    R.layout.item_app_picker, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Object item = items.get(position);
            if (holder instanceof HeaderViewHolder) {
                ((HeaderViewHolder) holder).tv.setText(((Header) item).text);
                return;
            }

            final AppInfo app = (AppInfo) item;
            AppViewHolder vh = (AppViewHolder) holder;
            vh.tvLabel.setText(app.label);
            vh.tvPkg.setText(app.pkg);
            vh.cb.setChecked(mSelected.contains(app.pkg));
            if (app.icon != null) {
                vh.ivIcon.setImageDrawable(app.icon);
            } else {
                vh.ivIcon.setImageResource(android.R.drawable.sym_def_app_icon);
            }
            vh.itemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleSelection(app.pkg);
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }
    }

    private static class HeaderViewHolder extends RecyclerView.ViewHolder {
        final TextView tv;

        HeaderViewHolder(@NonNull View itemView) {
            super(itemView);
            tv = (TextView) itemView;
        }
    }

    private static class AppViewHolder extends RecyclerView.ViewHolder {
        final ImageView ivIcon;
        final TextView tvLabel;
        final TextView tvPkg;
        final MaterialCheckBox cb;

        AppViewHolder(@NonNull View itemView) {
            super(itemView);
            ivIcon = (ImageView) itemView.findViewById(R.id.iv_app_icon);
            tvLabel = (TextView) itemView.findViewById(R.id.tv_app_label);
            tvPkg = (TextView) itemView.findViewById(R.id.tv_app_pkg);
            cb = (MaterialCheckBox) itemView.findViewById(R.id.cb_app);
        }
    }
}
