#pragma once
#include <QtWidgets>
class Syntax : public QSyntaxHighlighter {
public:
    using QSyntaxHighlighter::QSyntaxHighlighter;
    void highlightBlock(const QString& line) override {
        static QRegularExpression pattern(R"rx((//.*)|("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])')|(\b(?:enum|struct|String|int|char|void|bool|double|class|float|return|if|else|while|for|true|false|break|continue)\b)|(\b\d+(\.\d+)?\b)|(\b\w+(?=\s*\()))rx");
        auto it=pattern.globalMatch(line);
        while(it.hasNext()){
            auto m=it.next();
            setFormat(m.capturedStart(),m.capturedLength(),QColor(m.hasCaptured(1)?"#819192":m.hasCaptured(2)?"#a51012":m.hasCaptured(3)?"#0000b5":m.hasCaptured(4)?"#b36026":"#15264b"));
        }
    }
};
class Editor : public QPlainTextEdit {
    struct Breakpoint : QTextBlockUserData {};
    QWidget gutter;
public:
    Editor():gutter(this){
        setViewportMargins(44,0,0,0);gutter.installEventFilter(this);
        setTabStopDistance(32);setLineWrapMode(NoWrap);
        new Syntax(document());
        connect(this,&QPlainTextEdit::updateRequest,this,[this]{gutter.update();});
    }
    void keyPressEvent(QKeyEvent* e) override {
        auto c=textCursor();
        const auto before=c.block().text().left(c.positionInBlock());
        const auto after=c.block().text().mid(c.positionInBlock());
        const QString opens="([{", closes=")]}";
        const auto input=e->text();
        if(!isReadOnly() && !c.hasSelection() && !e->modifiers()){
            if(e->key()==Qt::Key_Return || e->key()==Qt::Key_Enter){
                QString indent=before.left(before.indexOf(QRegularExpression("\\S")));
                bool nested=before.trimmed().endsWith('{');
                c.beginEditBlock();
                c.insertText("\n"+indent+(nested?"    ":""));
                if(nested && after.startsWith('}')){
                    int pos=c.position();
                    c.insertText("\n"+indent);
                    c.setPosition(pos);
                }
                c.endEditBlock();setTextCursor(c);return;
            }
            if(e->key()==Qt::Key_Backspace && !before.isEmpty() && !after.isEmpty()
                && opens.contains(before.back()) && opens.indexOf(before.back())==closes.indexOf(after.front())){
                c.beginEditBlock();c.deleteChar();c.deletePreviousChar();c.endEditBlock();return;
            }
        }
        if(!isReadOnly() && input.size()==1 && !(e->modifiers() & (Qt::ControlModifier|Qt::AltModifier))){
            if(closes.contains(input) && !c.hasSelection() && after.startsWith(input)){
                c.movePosition(QTextCursor::Right);setTextCursor(c);return;
            }
            if(opens.contains(input) && (c.hasSelection() || after.isEmpty() || after.front().isSpace() || closes.contains(after.front()))
                && !before.contains("//") && before.count('"')%2==0 && before.count('\'')%2==0){
                c.insertText(input+c.selectedText()+closes.at(opens.indexOf(input)));
                c.movePosition(QTextCursor::Left);setTextCursor(c);return;
            }
        }
        QPlainTextEdit::keyPressEvent(e);
    }

    void underlineErrors(const QJsonArray& errors){
        QList<QTextEdit::ExtraSelection> marks;
        for(auto entry:errors){
            auto d=entry.toObject();
            auto b=document()->findBlockByNumber(d["startLine"].toInt()-1);
            if(!b.isValid() || b.length()<2)continue;
            int start=qBound(0,d["startColumn"].toInt()-1,b.length()-2);
            int end=qBound(start+1,d["endColumn"].toInt()-1,b.length()-1);
            QTextEdit::ExtraSelection m;
            m.cursor=QTextCursor(b);
            m.cursor.setPosition(b.position()+start);
            m.cursor.setPosition(b.position()+end,QTextCursor::KeepAnchor);
            m.format.setUnderlineStyle(QTextCharFormat::WaveUnderline);
            m.format.setUnderlineColor(QColor("#c02b32"));
            m.format.setToolTip(d["message"].toString().toHtmlEscaped());
            marks.append(m);
        }
        setExtraSelections(marks);
    }

    void toggleBreakpoint(QTextBlock block){
        if(!block.isValid())return;
        block.setUserData(block.userData()?nullptr:new Breakpoint);
        gutter.update();
    }
    bool hasBreakpoint(int line) const{
        return document()->findBlockByNumber(line-1).userData()!=nullptr;
    }
    void resizeEvent(QResizeEvent* e) override {
        QPlainTextEdit::resizeEvent(e);gutter.setGeometry(0,0,42,height());
    }
    bool eventFilter(QObject* o,QEvent* e) override {
        if(o==&gutter && e->type()==QEvent::MouseButtonPress){
            auto mouse=static_cast<QMouseEvent*>(e);
            if(mouse->button()!=Qt::LeftButton)return false;
            for(auto block=firstVisibleBlock();block.isValid();block=block.next()){
                auto rect=blockBoundingGeometry(block).translated(contentOffset());
                if(rect.top()>mouse->position().y())break;
                if(rect.bottom()>mouse->position().y()){toggleBreakpoint(block);break;}
            }
            return true;
        }
        if(o==&gutter&&e->type()==QEvent::Paint){
            QPainter p(&gutter);p.fillRect(gutter.rect(),QColor("#edf1f7"));p.setPen(QColor("#435773"));
            for(auto b=firstVisibleBlock();b.isValid();b=b.next()){
                int y=blockBoundingGeometry(b).translated(contentOffset()).top();
                if(y>height())break;
                if(b.userData()){
                    p.setBrush(QColor("#c33940"));
                    p.drawEllipse(QPoint(7,y+fontMetrics().height()/2),5,5);
                }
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
