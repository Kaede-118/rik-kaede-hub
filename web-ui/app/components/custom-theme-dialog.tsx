import * as React from "react";
import { useTranslation } from "react-i18next";

import { Button } from "~/components/ui/button";
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "~/components/ui/select";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "~/components/ui/dialog";
import { Textarea } from "~/components/ui/textarea";
import { CUSTOM_THEME_PRESETS } from "~/components/custom-theme-presets";
import type { CustomThemeCss } from "~/components/theme-provider";

const CUSTOM_THEME_EDITOR_ROWS = 14;

function mergeThemeCss(light: string, dark: string): string {
  if (light && dark) {
    return `${light}\n\n${dark}`;
  }

  return light || dark || "";
}

type CustomThemeDialogProps = {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  initialCss: CustomThemeCss;
  onSave: (css: CustomThemeCss) => void;
};

export function CustomThemeDialog({
  open,
  onOpenChange,
  initialCss,
  onSave,
}: CustomThemeDialogProps) {
  const { t } = useTranslation();
  const [cssDraft, setCssDraft] = React.useState(() =>
    mergeThemeCss(initialCss.light, initialCss.dark),
  );
  // 预设下拉：选中后把对应 CSS 填进编辑器，仍可继续手改
  const [presetId, setPresetId] = React.useState("custom");

  React.useEffect(() => {
    if (!open) {
      return;
    }

    setCssDraft(mergeThemeCss(initialCss.light, initialCss.dark));
    setPresetId("custom");
  }, [initialCss.light, initialCss.dark, open]);

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[85svh] max-w-3xl overflow-y-auto">
        <DialogHeader>
          <DialogTitle>{t("custom_theme_dialog.title")}</DialogTitle>
          <DialogDescription>{t("custom_theme_dialog.description")}</DialogDescription>
        </DialogHeader>

        <div className="space-y-4">
          <div className="space-y-2">
            <div className="flex items-center justify-between gap-2">
              <div className="text-sm font-medium">
                {t("custom_theme_dialog.theme_variables")}
              </div>
              <div className="flex items-center gap-2">
                <span className="text-xs text-muted-foreground">
                  {t("custom_theme_dialog.preset_label")}
                </span>
                <Select
                  value={presetId}
                  onValueChange={(value) => {
                    setPresetId(value);
                    const preset = CUSTOM_THEME_PRESETS.find((item) => item.id === value);
                    if (preset?.css) {
                      setCssDraft(preset.css);
                    }
                  }}
                >
                  <SelectTrigger className="h-8 w-36 text-xs">
                    <SelectValue />
                  </SelectTrigger>
                  <SelectContent>
                    {CUSTOM_THEME_PRESETS.map((preset) => (
                      <SelectItem key={preset.id} value={preset.id}>
                        {t(preset.labelKey)}
                      </SelectItem>
                    ))}
                  </SelectContent>
                </Select>
              </div>
            </div>
            <Textarea
              value={cssDraft}
              onChange={(event) => {
                setCssDraft(event.target.value);
                setPresetId("custom");
              }}
              placeholder={t("custom_theme_dialog.theme_placeholder")}
              rows={CUSTOM_THEME_EDITOR_ROWS}
              className="field-sizing-content min-h-56 max-h-[60svh] overflow-y-auto font-mono text-xs"
            />
          </div>

          <div className="text-sm text-muted-foreground">
            {t("custom_theme_dialog.tip")}{" "}
            <a
              href="https://tweakcn.com/"
              target="_blank"
              rel="noopener noreferrer"
              className="text-primary hover:underline"
            >
              https://tweakcn.com/
            </a>
          </div>
        </div>

        <DialogFooter>
          <Button
            type="button"
            variant="outline"
            onClick={() => {
              onOpenChange(false);
            }}
          >
            {t("custom_theme_dialog.cancel")}
          </Button>
          <Button
            type="button"
            onClick={() => {
              let lightCss = cssDraft.match(/:root\s*\{[\s\S]*?\}/)?.[0]?.trim() ?? "";
              let darkCss =
                cssDraft.match(/(?:\.dark|:root\.dark)\s*\{[\s\S]*?\}/)?.[0]?.trim() ?? "";

              if (!lightCss && !darkCss && cssDraft.trim()) {
                lightCss = cssDraft.trim();
              }

              onSave({
                light: lightCss,
                dark: darkCss,
              });
              onOpenChange(false);
            }}
          >
            {t("custom_theme_dialog.save_and_apply")}
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}
