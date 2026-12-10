#pragma once
#include <QtWidgets>
class Syntax : public QSyntaxHighlighter {
public:
    using QSyntaxHighlighter::QSyntaxHighlighter;
    void highlightBlock(const QString& line) override {
        static QRegularExpression pattern(R"rx((//.*)|("(?:\\.|[^"\\])*")|(\b(?:int|void|bool|double|class|float|return|if|else|while|for|true|false|break|continue)\b)|(\b\d+(\.\d+)?\b)|(\b\w+(?=\s*\()))rx");
        auto it=pattern.globalMatch(line);
        while(it.hasNext()){
            auto m=it.next();
            setFormat(m.capturedStart(),m.capturedLength(),QColor(m.hasCaptured(1)?"#819192":m.hasCaptured(2)?"#a51012":m.hasCaptured(3)?"#0000b5":m.hasCaptured(4)?"#b36026":"#15264b"));
        }
    }
};
class Editor : public QPlainTextEdit {
    QWidget gutter;
public:
    Editor():gutter(this){
        setViewportMargins(44,0,0,0);gutter.installEventFilter(this);
        setTabStopDistance(32);setLineWrapMode(NoWrap);
        new Syntax(document());
        connect(this,&QPlainTextEdit::updateRequest,this,[this]{gutter.update();});
    }
    void resizeEvent(QResizeEvent* e) override {
        QPlainTextEdit::resizeEvent(e);gutter.setGeometry(0,0,42,height());
    }
    bool eventFilter(QObject* o,QEvent* e) override {
        if(o==&gutter&&e->type()==QEvent::Paint){
            QPainter p(&gutter);p.fillRect(gutter.rect(),QColor("#edf1f7"));p.setPen(QColor("#435773"));
            for(auto b=firstVisibleBlock();b.isValid();b=b.next()){
                int y=blockBoundingGeometry(b).translated(contentOffset()).top();
                if(y>height())break;
                p.drawText(0,y,32,fontMetrics().height(),Qt::AlignRight|Qt::AlignVCenter,QString::number(b.blockNumber()+1));
            }
            return true;
        }
        return QPlainTextEdit::eventFilter(o,e);
    }
    std::function<void(int,int)> inspect;
    void mouseReleaseEvent(QMouseEvent* e) override {
        QPlainTextEdit::mouseReleaseEvent(e);
        auto c=textCursor();
        if(inspect && e->button()==Qt::LeftButton && !c.hasSelection())
            inspect(c.blockNumber()+1,c.positionInBlock()+1);
    }
    void mark(QJsonObject o){
        int line=o["startLine"].toInt();
        auto a=document()->findBlockByNumber(line-1);
        auto b=document()->findBlockByNumber(o["endLine"].toInt()-1);
        if(!a.isValid() || !b.isValid()){locate(line);return;}
        QTextEdit::ExtraSelection mark;
        mark.cursor=QTextCursor(a);
        mark.cursor.setPosition(a.position()+qBound(0,o["startColumn"].toInt()-1,a.length()-1));
        mark.cursor.setPosition(b.position()+qBound(0,o["endColumn"].toInt()-1,b.length()-1),QTextCursor::KeepAnchor);
        mark.format.setBackground(QColor("#ffdfa0"));
        setExtraSelections({mark});
        if(!viewport()->rect().intersects(cursorRect(mark.cursor))){setTextCursor(mark.cursor);centerCursor();}
    }
    void locate(int line){
        auto b=document()->findBlockByNumber(line-1);
        if(!b.isValid()){setExtraSelections({});return;}
        QTextEdit::ExtraSelection s;
        s.cursor=QTextCursor(b);s.format.setBackground(QColor("#c8dfff"));
        s.format.setProperty(QTextFormat::FullWidthSelection,true);
        setExtraSelections({s});
        if(!viewport()->rect().intersects(cursorRect(s.cursor))){
            setTextCursor(s.cursor);centerCursor();
        }
    }
};
